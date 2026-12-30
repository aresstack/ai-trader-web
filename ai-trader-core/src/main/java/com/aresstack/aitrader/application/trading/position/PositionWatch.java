package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.events.UpcomingEvents;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.plan.PlanExits;
import com.aresstack.aitrader.application.trading.plan.PlanHolding;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.HoldingPeriod;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.Holding;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategyDefinition;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Keeps an eye on everything the user holds, in the depot of the bank and in their practice accounts, and says what is
 * going on with each position. The window, the notices and the advisors share it, so they never say different things.
 *
 * <p>Whoever shows the positions uses {@link #follow}; only then prices are followed. {@link #look} is for callers that
 * may wait. Reads only: nothing in here can create or change an order.
 */
public final class PositionWatch implements AutoCloseable {
    /** What the watch needs to know besides; asked for each time, because some of it starts later than the watch. */
    public interface Surroundings {
        ProductLinks links();

        Optional<ProductSituations> products();

        Optional<AlertDesk> alarms();

        Optional<UpcomingEvents> events();

        CurrencyRates rates();

        ProductReminders reminders();

        /** What the trade ideas advise about a position; empty while they have not looked at it. */
        Optional<PositionAdvice> advice(OwnPosition position);

        /** Called on any thread whenever one of these answers may have changed. */
        Subscription onChange(Runnable listener);
    }

    /**
     * What is held at one moment.
     *
     * @param positions the most pressing first
     * @param complete  whether every one of them has been looked at
     * @param depot     whether the depot of the bank could be read; only then nothing in the list means that nothing is there
     */
    public record Board(List<WatchedPosition> positions, boolean complete, boolean depot) {
        static final Board EMPTY = new Board(List.of(), false, false);

        public Board {
            positions = List.copyOf(positions);
        }

        /** Whether something has to be done, in a few words. */
        public String summary() {
            long now = count(Urgency.ACT), today = count(Urgency.LOOK);
            if (now > 0) return now + " dringend" + (today > 0 ? ", " + today + " zum Ansehen" : "");
            if (today > 0) return today + " zum Ansehen";
            if (positions.isEmpty()) return "";
            return complete ? "Alles ruhig" : "Wird geprüft …";
        }

        public long count(Urgency urgency) {
            return positions.stream().filter(WatchedPosition::seen).filter(one -> one.urgency() == urgency).count();
        }

        public Optional<WatchedPosition> find(String key) {
            return positions.stream().filter(one -> one.position().key().equals(key)).findFirst();
        }
    }

    private static final System.Logger LOG = System.getLogger(PositionWatch.class.getName());
    /** The rules of a plan read finished candles, so they have nothing new to say every second. */
    private static final Duration RULES_LAST = Duration.ofMinutes(5);

    private record Exits(PlanVersion version, Instant at, List<PositionRules.PlanExit> said) {
    }

    private final TradingDesk desk;
    private final List<PositionSource> bank, practice;
    private final Surroundings around;
    private final Clock clock;
    private final Executor worker;
    private final Duration pace;
    private final PlanExits rules;

    private final List<Consumer<Board>> followers = new CopyOnWriteArrayList<>();
    private final AtomicBoolean waiting = new AtomicBoolean();
    /** One round at a time. */
    private final Object round = new Object();
    private boolean busy, again;
    private final Map<String, Exits> exits = new HashMap<>();
    /** How the products that are followed stand, by the id of the product. */
    private final Map<String, ProductSituation> newest = new ConcurrentHashMap<>();
    private final Map<String, Subscription> streams = new HashMap<>();
    private final List<Subscription> changes = new ArrayList<>();
    private volatile Board board = Board.EMPTY;
    private volatile boolean closed;

    /** @param pace pause between two rounds while prices move; zero to work at once, for tests */
    public PositionWatch(TradingDesk desk, PositionSource bank, List<PositionSource> practice, Surroundings around, Duration pace) {
        this.desk = Objects.requireNonNull(desk, "desk");
        this.bank = List.of(bank);
        this.practice = List.copyOf(practice);
        this.around = Objects.requireNonNull(around, "around");
        this.pace = Objects.requireNonNull(pace, "pace");
        clock = desk.environment().clock();
        worker = desk.environment().worker();
        rules = new PlanExits(desk.environment(), desk.data(), desk.strategies());
    }

    /** What was seen last. Never waits. */
    public Board now() {
        return board;
    }

    /** Tells at once what was seen last and then every change, on a background thread. */
    public Subscription follow(Consumer<Board> listener) {
        Objects.requireNonNull(listener, "listener");
        boolean first = followers.isEmpty();
        followers.add(listener);
        if (board.complete() || !board.positions().isEmpty()) listener.accept(board);
        execute(() -> {
            if (first) connect();
            due();
        });
        AtomicBoolean ended = new AtomicBoolean();
        return () -> {
            if (!ended.compareAndSet(false, true)) return;
            followers.remove(listener);
            if (followers.isEmpty()) execute(this::disconnect);
        };
    }

    /**
     * What the user holds of one security and of everything that moves with it, for a page about it: told as soon as it
     * is known and then after every change, on a background thread. Looks at nothing else and follows no other price, so
     * the page may stay open all day.
     */
    public Subscription follow(Instrument security, Consumer<RelatedPositions> listener) {
        return new RelatedWatch(new RelatedWatch.Sources(bank, practice), desk.data(), around.links(), worker, pace, Objects.requireNonNull(security, "security"),
                Objects.requireNonNull(listener, "listener")).start();
    }

    /** Looks at everything once more and returns when that is done. */
    public Board look() {
        synchronized (round) {
            // Only the thread of a round gets here during it: what the round has just begun to follow already had news.
            again = busy;
            if (busy) return board;
            busy = true;
            try {
                do {
                    again = false;
                    if (!closed) round();
                } while (again);
            } finally {
                busy = false;
            }
            return board;
        }
    }

    /**
     * How the positions with a trade plan stand right now, for whoever speaks up about them without showing them. Waits
     * for the answers, follows no prices, and asks for nothing at all while there is no plan.
     */
    public Board planned() {
        List<TradePlan> plans = desk.plans().plans();
        if (closed || plans.isEmpty()) return new Board(List.of(), true, false);
        synchronized (round) {
            Set<String> keys = new HashSet<>();
            List<WatchedPosition> seen = new ArrayList<>();
            for (OwnPosition position : held()) {
                if (PositionMarks.plan(plans, InstrumentRef.of(position.instrument()), InstrumentRef.of(around.links().find(position.instrument()).subject())).isEmpty()) continue;
                keys.add(position.key());
                try {
                    seen.add(watched(position, plans));
                } catch (RuntimeException failure) {
                    LOG.log(System.Logger.Level.WARNING, "Eine Position ließ sich nicht prüfen.", failure);
                }
            }
            forgetAllBut(keys);
            return new Board(seen.stream().sorted(WatchedPosition.ORDER).toList(), true, depot());
        }
    }

    // ── When to look ────────────────────────────────────────────

    private void connect() {
        synchronized (round) {
            if (closed || followers.isEmpty() || !changes.isEmpty()) return;
            bank.forEach(source -> changes.add(source.onChange(this::due)));
            practice.forEach(source -> changes.add(source.onChange(this::due)));
            changes.add(desk.plans().onChange(plan -> due()));
            changes.add(around.onChange(this::due));
        }
    }

    private void disconnect() {
        synchronized (round) {
            if (!closed && !followers.isEmpty()) return;
            changes.forEach(Subscription::close);
            changes.clear();
            streams.values().forEach(Subscription::close);
            streams.clear();
            newest.clear();
        }
    }

    /** Something has changed: looks soon, but not more often than anybody can read. */
    private void due() {
        if (closed || followers.isEmpty() || !waiting.compareAndSet(false, true)) return;
        Runnable work = () -> {
            waiting.set(false);
            if (followers.isEmpty()) return;
            try {
                look();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Die Positionen ließen sich nicht prüfen.", failure);
            }
        };
        if (pace.isZero()) execute(work);
        else CompletableFuture.delayedExecutor(pace.toMillis(), TimeUnit.MILLISECONDS, this::execute).execute(work);
    }

    private void execute(Runnable work) {
        try {
            worker.execute(work);
        } catch (RuntimeException closing) {
            // The program ends.
            waiting.set(false);
        }
    }

    @Override public void close() {
        closed = true;
        followers.clear();
        execute(this::disconnect);
    }

    // ── One round ───────────────────────────────────────────────

    private void round() {
        boolean depot = depot();
        List<OwnPosition> held = held();
        Map<String, WatchedPosition> seen = new LinkedHashMap<>();
        boolean fresh = false;
        for (OwnPosition position : held) {
            WatchedPosition before = board.find(position.key()).filter(WatchedPosition::seen).orElse(null);
            fresh |= before == null;
            seen.put(position.key(), before != null ? before : WatchedPosition.unseen(position, around.links().find(position.instrument())));
        }
        // What is new is on show before anybody has thought about it, and what is known already keeps its words meanwhile.
        if (fresh) publish(seen, false, depot);
        follow(held);
        List<TradePlan> plans = desk.plans().plans();
        for (OwnPosition position : held) {
            if (closed) return;
            try {
                seen.put(position.key(), watched(position, plans));
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Eine Position ließ sich nicht prüfen.", failure);
            }
            if (fresh) publish(seen, false, depot);
        }
        forgetAllBut(seen.keySet());
        publish(seen, true, depot);
    }

    private boolean depot() {
        return bank.stream().allMatch(PositionSource::known);
    }

    private List<OwnPosition> held() {
        List<OwnPosition> held = new ArrayList<>();
        bank.forEach(source -> held.addAll(source.read()));
        practice.forEach(source -> held.addAll(source.read()));
        return held;
    }

    /** What the rules of a plan have observed about a position nobody holds any more. */
    private void forgetAllBut(Set<String> keys) {
        exits.keySet().retainAll(keys);
        rules.retain(keys);
    }

    private void publish(Map<String, WatchedPosition> seen, boolean complete, boolean depot) {
        Board next = new Board(seen.values().stream().sorted(WatchedPosition.ORDER).toList(), complete, depot);
        board = next;
        followers.forEach(follower -> follower.accept(next));
    }

    /** Follows the prices of what is held as long as somebody watches. */
    private void follow(List<OwnPosition> held) {
        if (followers.isEmpty()) return;
        Map<String, Runnable> wanted = new LinkedHashMap<>();
        for (OwnPosition position : held) {
            ProductSituations products = around.links().find(position.instrument()).product() ? around.products().orElse(null) : null;
            String id = position.instrument().id();
            if (products != null) {
                wanted.put("product:" + id, () -> streams.put("product:" + id, products.follow(position.instrument(), situation -> {
                    newest.put(id, situation);
                    due();
                })));
            }
            // The practice account follows its prices itself.
            if (position.listing() == null || position.practising()) continue;
            String venue = "quote:" + position.listing().id().value();
            wanted.put(venue, () -> streams.put(venue, desk.data().followQuote(position.listing(), quote -> due(), failure -> { })));
        }
        streams.entrySet().removeIf(stream -> {
            if (wanted.containsKey(stream.getKey())) return false;
            stream.getValue().close();
            return true;
        });
        wanted.forEach((key, open) -> {
            if (!streams.containsKey(key)) open.run();
        });
    }

    // ── One position ────────────────────────────────────────────

    private WatchedPosition watched(OwnPosition position, List<TradePlan> plans) {
        Instant now = clock.instant();
        ProductLink link = around.links().find(position.instrument());
        ProductSituation product = link.product() ? product(position, link) : null;
        TradePlan plan = PositionMarks.plan(plans, InstrumentRef.of(position.instrument()), InstrumentRef.of(link.subject())).orElse(null);
        PositionMarks marks = new PositionMarks(around.rates());
        PositionRange range = marks.range(position, product, plan, around.alarms().map(AlertDesk::all).orElse(List.of()), now);
        PositionAdvice advice = around.advice(position).orElse(null);
        BigDecimal advised = advice == null || link.product() && !range.underlying() ? null
                : marks.converted(advice.stop(), advice.position().security().currency(), range.currency());
        UpcomingEvent report = around.events().flatMap(events -> events.nextReport(link.subject())).orElse(null);
        LocalDate leave = plan == null ? null : leave(plan, position);
        List<PositionNote> notes = PositionRules.notes(new PositionRules.Facts(position, link, product, range, plan, exits(position, plan, now), leave, advice, advised, report,
                around.reminders(), LocalDate.now(clock)));
        return new WatchedPosition(position, link, product, plan, range, leave, advice, report, notes);
    }

    private ProductSituation product(OwnPosition position, ProductLink link) {
        Holding holding = new Holding(position.quantity(), Optional.ofNullable(position.cost()));
        ProductSituation followed = newest.get(position.instrument().id());
        if (followed != null && followed.link().equals(link)) return followed.of(holding);
        // Without knowing what moves it there is nothing to wait for; the round after the answer has come knows more.
        return link.known() ? around.products().map(products -> products.now(position.instrument(), holding)).orElse(null) : null;
    }

    /** The last day on which the plan, as it is now, wanted to hold it; {@code null} when it names none. */
    private LocalDate leave(TradePlan plan, OwnPosition position) {
        TradingCalendar calendar = desk.data().calendar(position.listing() == null ? "" : position.listing().exchangeId());
        HoldingPeriod period = PlanHolding.of(plan.current().thesis(), position.since() == null ? PlanExits.since(plan) : position.since(), calendar);
        return period.exitPlanned() ? LocalDate.ofInstant(period.exitLatest(), calendar.zone()) : null;
    }

    private List<PositionRules.PlanExit> exits(OwnPosition position, TradePlan plan, Instant now) {
        if (plan == null || position.listing() == null || position.cost() == null || position.cost().signum() <= 0) return List.of();
        Exits last = exits.get(position.key());
        if (last != null && last.version().equals(plan.current()) && last.at().plus(RULES_LAST).isAfter(now)) return last.said();
        List<PositionRules.PlanExit> said = List.of();
        try {
            said = rules.evaluate(position.key(), plan, new PlanExits.Held(position.listing(), position.since() == null ? PlanExits.since(plan) : position.since(),
                    position.cost(), position.currency(), position.quantity())).signals().stream().filter(signal -> told(plan, signal))
                    .map(signal -> new PositionRules.PlanExit(desk.strategies().definition(signal.strategyId()).map(StrategyDefinition::name).orElse("Ausstiegsregel"), signal))
                    .toList();
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.DEBUG, "Die Ausstiegsregeln eines Plans ließen sich nicht prüfen.", unavailable);
        }
        exits.put(position.key(), new Exits(plan.current(), now, said));
        return said;
    }

    /** That the idea is refuted or its time is over is said in other words, unless the plan wants to be out on the same day. */
    private static boolean told(TradePlan plan, ExitSignal signal) {
        if (!StrategyIds.E5_THESIS_AND_DEADLINE.equals(signal.strategyId())) return true;
        return plan.current().exits().stream().filter(spec -> spec.strategyId().equals(signal.strategyId())).map(StrategySpec::parameters)
                .map(parameters -> parameters.get("intradayClose")).anyMatch(same -> same != null && same.signum() > 0);
    }
}
