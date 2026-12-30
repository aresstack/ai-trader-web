package demo.ui.fx.account;

import com.aresstack.aitrader.application.depot.DepotCourse;
import com.aresstack.aitrader.application.depot.DepotDays;
import com.aresstack.aitrader.application.depot.DepotPart;
import com.aresstack.aitrader.application.depot.DepotRisk;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.application.practice.PracticeReport;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.product.ProductSituations;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayMoment;
import com.aresstack.aitrader.application.today.cards.DepotSource;
import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductSituation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Follows the depot a window shows: what the day did to each holding, how its products stand, where the risk is, and the
 * course of the whole. Works beside the JavaFX thread every few seconds, and only while the window is on screen.
 */
public final class DepotWatch implements AutoCloseable {
    private static final Duration EVERY = Duration.seconds(3);
    private static final AtomicInteger READERS = new AtomicInteger();

    /**
     * One holding.
     *
     * @param course    of its day; null while not known
     * @param situation of a product; null for a share, and while not known
     */
    public record Row(DepotDays.Held held, DepotPart part, TodayLine.Course course, ProductSituation situation) {
    }

    /**
     * @param rows    by the instrument id of the position
     * @param reading what the day did; null before anything is known
     * @param course  empty with fewer than two days
     * @param index   what the course is compared with
     */
    public record State(AccountId account, Map<String, Row> rows, DepotDays.Reading reading, List<DepotPart> parts, List<DepotRisk.Statement> risk,
                        List<DepotCourse.Point> course, DepotDesk.Index index, LocalDate today) {
        private static final State EMPTY = new State(null, Map.of(), null, List.of(), List.of(), List.of(), DepotDesk.INDEXES.getFirst(), null);

        public static State empty() {
            return EMPTY;
        }
    }

    private final DepotDesk desk;
    private final AccountOverviewController accounts;
    private final Executor worker;
    private final Supplier<PracticeReport> report;
    private final BooleanSupplier showing;
    private final Consumer<State> listener;
    private final String reader = "depot-window-" + READERS.incrementAndGet();
    private final AtomicBoolean busy = new AtomicBoolean();
    private final Map<String, ProductSituation> situations = new ConcurrentHashMap<>();
    private final Map<String, Subscription> following = new HashMap<>();
    private final Timeline clock = new Timeline(new KeyFrame(EVERY, event -> read()));
    private DepotCourse.Day kept;
    private String keptFor = "";
    private boolean watched;
    private volatile boolean closed;

    /**
     * Made and closed on the JavaFX thread.
     *
     * @param report   the chosen practice account; null while a depot of the bank is chosen
     * @param listener told on the JavaFX thread
     */
    public DepotWatch(DepotDesk desk, AccountOverviewController accounts, Executor worker, Supplier<PracticeReport> report, BooleanSupplier showing, Consumer<State> listener) {
        this.desk = desk;
        this.accounts = accounts;
        this.worker = worker;
        this.report = report;
        this.showing = showing;
        this.listener = listener;
        clock.setCycleCount(Timeline.INDEFINITE);
        clock.play();
    }

    /** Look now, e.g. because another depot was chosen. */
    public void read() {
        if (closed) return;
        boolean wanted = showing.getAsBoolean();
        DepotDays days = desk.days();
        if (days == null) return;
        if (watched != wanted) {
            watched = wanted;
            days.watched(reader, wanted);
        }
        AccountId account = accounts.selectedProperty().get();
        AccountPortfolio portfolio = accounts.portfolioProperty().get();
        if (!wanted) return;
        if (account == null || portfolio == null) {
            listener.accept(State.EMPTY);
            return;
        }
        List<TodayInstruments.Found> known = new ArrayList<>();
        for (AccountPosition position : portfolio.positions()) {
            accounts.practiceInstrument(position.instrumentId()).ifPresent(kept -> known.add(new TodayInstruments.Found(kept.instrument(), kept.listing())));
        }
        String currency = portfolio.currency() == null || portfolio.currency().isBlank() ? "EUR" : portfolio.currency();
        DepotSource.Depot depot = new DepotSource.Depot("", currency, portfolio.netValue(), portfolio.positions(), List.of(), known, null);
        PracticeReport practice = PracticeAccounts.isPractice(account) ? report.get() : null;
        if (!busy.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                State state = state(account, depot, days, practice);
                Platform.runLater(() -> {
                    if (!closed && Objects.equals(account, accounts.selectedProperty().get())) listener.accept(state);
                });
            } finally {
                busy.set(false);
            }
        });
    }

    private State state(AccountId account, DepotSource.Depot depot, DepotDays days, PracticeReport practice) {
        TodayMoment moment = TodayMoment.at(desk.clock().instant());
        DepotDays.Reading reading = days.read(depot, reader, moment);
        follow(reading);
        Map<String, Row> rows = new HashMap<>();
        List<DepotPart> parts = new ArrayList<>();
        for (DepotDays.Held held : reading.holdings()) {
            String id = held.value().position().instrumentId();
            ProductSituation situation = situations.get(id);
            DepotPart part = desk.part(held, situation);
            parts.add(part);
            rows.put(id, new Row(held, part, days.course(held, reading).orElse(null), situation));
        }
        DepotDesk.Index index = desk.index();
        List<DepotCourse.Point> course = practice != null ? course(practice, index) : PracticeAccounts.isPractice(account) ? List.of() : course(account.value(), depot, reading, index);
        return new State(account, rows, reading, parts, DepotRisk.of(parts, moment.today()), course, index, moment.today());
    }

    /** Each product is followed as long as it is held. Only the one reading that runs changes this list. */
    private void follow(DepotDays.Reading reading) {
        ProductSituations all = desk.services().find(ProductSituations.class).orElse(null);
        if (all == null) return;
        Set<String> held = new HashSet<>();
        synchronized (following) {
            if (closed) return;
            for (DepotDays.Held one : reading.holdings()) {
                Instrument paper = one.value().instrument();
                String id = one.value().position().instrumentId();
                if (paper == null || !desk.services().findOr(ProductLinks.class, ProductLinks.none()).find(paper).product()) continue;
                held.add(id);
                following.computeIfAbsent(id, unused -> all.follow(paper, situation -> situations.put(id, situation)));
            }
            following.keySet().removeIf(id -> {
                if (held.contains(id)) return false;
                following.get(id).close();
                situations.remove(id);
                return true;
            });
        }
    }

    // ── The course ──────────────────────────────────────────────

    private List<DepotCourse.Point> course(PracticeReport practice, DepotDesk.Index index) {
        List<DepotCourse.Day> days = practice.days().stream().map(day -> new DepotCourse.Day(day.day(), day.value().doubleValue(), null, "")).toList();
        return days.size() < 2 ? List.of() : DepotCourse.ofTotal(days, practice.startCapital().doubleValue(), closes(index));
    }

    private List<DepotCourse.Point> course(String account, DepotSource.Depot depot, DepotDays.Reading reading, DepotDesk.Index index) {
        remember(account, depot, reading);
        List<DepotCourse.Day> days = desk.courses().days(account);
        return days.size() < 2 ? List.of() : DepotCourse.of(days, closes(index), TodayMoment::previousTradingDay);
    }

    private NavigableMap<LocalDate, Double> closes(DepotDesk.Index index) {
        return desk.closes(index);
    }

    /** The bank does not tell what a depot was worth on another day, so each day is kept while the program runs. */
    private void remember(String account, DepotSource.Depot depot, DepotDays.Reading reading) {
        if (reading.pending() || reading.newest() == null || reading.unknown() > 0 || reading.holdings().isEmpty()) return;
        if (reading.holdings().stream().anyMatch(held -> held.value().marketValue() == null)) return;
        double value = depot.value() != null && depot.value().signum() > 0 ? depot.value().doubleValue()
                : reading.holdings().stream().map(held -> held.value().marketValue()).reduce(BigDecimal.ZERO, BigDecimal::add).doubleValue();
        DepotCourse.Day now = new DepotCourse.Day(reading.newest(), value, reading.gained().isPresent() ? reading.gained().getAsDouble() : null, held(depot));
        // Small steps of the prices need no writing.
        if (keptFor.equals(account) && kept != null && kept.day().equals(now.day()) && kept.held().equals(now.held()) && Math.abs(kept.value() - value) < value / 1000) return;
        List<DepotCourse.Day> before = desk.courses().days(account);
        if (!before.isEmpty() && before.getLast().day().isAfter(now.day())) return;
        desk.courses().save(account, DepotCourse.with(before, now));
        kept = now;
        keptFor = account;
    }

    /** Tells whether the same pieces are held; says nothing about which. */
    private static String held(DepotSource.Depot depot) {
        return Integer.toHexString(depot.positions().stream().filter(position -> position.quantity() != null && position.quantity().signum() != 0)
                .map(position -> position.instrumentId() + "=" + position.quantity().stripTrailingZeros().toPlainString()).sorted().toList().hashCode());
    }

    @Override public void close() {
        closed = true;
        clock.stop();
        DepotDays days = desk.days();
        if (days != null) days.watched(reader, false);
        synchronized (following) {
            following.values().forEach(Subscription::close);
            following.clear();
        }
    }
}
