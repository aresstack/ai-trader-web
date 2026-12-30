package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * The plans in the charts: where one buys, gives up and takes the gain. In a chart of the share the lines can be dragged,
 * and the plan gets another version with the new price; in a chart in another currency they stand at today's exchange
 * rate and cannot. The chart of a product that a plan buys shows what the product is worth at those three prices.
 *
 * <p>One plan for a security is enough to look at: the one in work, else the one changed last. Another one is shown
 * besides only while its alarms are on. The charts ask often, so everything is answered from memory.
 */
public final class PlanPriceLines implements PriceLines.Source, AutoCloseable {
    private static final System.Logger LOG = System.getLogger(PlanPriceLines.class.getName());
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    /** What a warrant is worth at the stop changes with the days and with the mood of the market, not with every price. */
    private static final Duration LASTS = Duration.ofMinutes(10);
    private static final ExchangeRate AS_IT_IS = CurrencyRates.none().rate("EUR", "EUR").orElseThrow();

    /** What a product costs at the three prices of a plan; {@code null} when that cannot be told. */
    private record Worth(int version, PlanSize size, Instant at) {
    }

    private final TradePlans plans;
    private final PlanAlarms alarms;
    private final PlanMoves moves;
    private final Function<TradePlan, PlanSize> sizes;
    private final PriceLines charts;
    private final CurrencyRates rates;
    private final Clock clock;
    private final Executor worker;
    private final Consumer<String> problem;
    private final List<Subscription> subscriptions = new ArrayList<>();
    private final Map<PlanId, Worth> worths = new ConcurrentHashMap<>();
    private final Set<PlanId> asking = ConcurrentHashMap.newKeySet();
    /** Where a line was dragged to, by its id, until the plan has the price. */
    private final Map<String, BigDecimal> moving = new ConcurrentHashMap<>();
    private volatile List<TradePlan> running = List.of();
    private volatile PlanId working;

    /**
     * @param sizes   what one piece of a plan's product costs at its three prices; may block and fail
     * @param worker  runs everything that may block
     * @param problem told in German why a price was not taken; on the worker
     */
    public PlanPriceLines(TradePlans plans, PlanAlarms alarms, PlanMoves moves, Function<TradePlan, PlanSize> sizes, PriceLines charts,
                          CurrencyRates rates, Clock clock, Executor worker, Consumer<String> problem) {
        this.plans = Objects.requireNonNull(plans, "plans");
        this.alarms = Objects.requireNonNull(alarms, "alarms");
        this.moves = Objects.requireNonNull(moves, "moves");
        this.sizes = Objects.requireNonNull(sizes, "sizes");
        this.charts = Objects.requireNonNull(charts, "charts");
        this.rates = Objects.requireNonNull(rates, "rates");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
        this.problem = Objects.requireNonNull(problem, "problem");
        read();
        subscriptions.add(plans.onChange(changed -> {
            read();
            charts.changed();
        }));
        subscriptions.add(rates.onChange(charts::changed));
        subscriptions.add(charts.register(this));
    }

    private void read() {
        running = plans.plans().stream().filter(plan -> plan.current().levels().isPresent() && plan.current().thesis().direction() != Direction.SHORT
                && (plan.current().state() == ThesisState.ACTIVE || plan.current().state() == ThesisState.EXPIRED)).toList();
    }

    /** The plan the user is working on: of several plans for a security its lines are the ones to show. */
    public void working(PlanId plan) {
        if (Objects.equals(plan, working)) return;
        working = plan;
        charts.changed();
    }

    // ---- lines ----

    @Override public List<Line> lines(Instrument instrument, Listing listing) {
        InstrumentRef charted = InstrumentRef.of(instrument);
        List<Line> lines = new ArrayList<>();
        List<TradePlan> own = shown(plan -> plan.underlyingInstrument().sameInstrument(charted));
        for (TradePlan plan : own) share(lines, plan, name(plan, own), listing);
        List<TradePlan> buying = shown(plan -> !plan.underlyingInstrument().sameInstrument(charted) && plan.current().product().map(charted::sameInstrument).orElse(false));
        for (TradePlan plan : buying) product(lines, plan, name(plan, buying));
        return lines;
    }

    private List<TradePlan> shown(Predicate<TradePlan> about) {
        List<TradePlan> all = running.stream().filter(about).toList();
        if (all.isEmpty()) return all;
        PlanId first = all.stream().filter(plan -> plan.current().state() == ThesisState.ACTIVE)
                .min(Comparator.comparing((TradePlan plan) -> !plan.id().equals(working))).map(TradePlan::id).orElse(null);
        return all.stream().filter(plan -> plan.id().equals(first) || !alarms.on(plan.id()).isEmpty()).toList();
    }

    private static String name(TradePlan plan, List<TradePlan> shown) {
        return shown.size() == 1 ? "Plan: " : "Plan vom " + DAY.format(plan.versions().get(0).createdAt().atZone(ZoneId.systemDefault())) + ": ";
    }

    private void share(List<Line> lines, TradePlan plan, String name, Listing chart) {
        PlanLevels levels = plan.current().levels().orElseThrow();
        ExchangeRate rate = rate(levels.currency(), chart).orElse(null);
        // Without a rate the lines would stand at wrong prices.
        if (rate == null) return;
        Set<PlanPrice> watched = alarms.on(plan.id());
        for (PlanPrice which : PlanPrice.values()) {
            String id = plan.id().value() + "/" + which.name();
            BigDecimal price = moving.getOrDefault(id, which.of(levels));
            lines.add(new Line(id, which.kind(), rate.same() ? price : AlertText.rounded(rate.convert(price)),
                    name + which.label() + (rate.same() ? "" : " " + AlertText.price(price, levels.currency())) + (watched.contains(which) ? " mit Alarm" : ""), rate.same()));
        }
    }

    /** Points need no rate, and neither does a price of which nobody names the currency. */
    private Optional<ExchangeRate> rate(String currency, Listing chart) {
        Optional<CurrencyUnit> from = CurrencyUnit.of(currency), to = chart == null ? Optional.empty() : CurrencyUnit.of(chart.currency());
        return from.isEmpty() || to.isEmpty() || from.equals(to) ? Optional.of(AS_IT_IS) : rates.rate(from.get().code(), to.get().code());
    }

    /**
     * What the product is worth when the share is there. These are no prices anybody has decided on, so the lines are
     * those of an idea; the chart of the share, which carries over what others have for its products, leaves them out.
     */
    private void product(List<Line> lines, TradePlan plan, String name) {
        PlanSize worth = worth(plan).orElse(null);
        if (worth == null) return;
        PlanLevels levels = plan.current().levels().orElseThrow();
        for (PlanPrice which : PlanPrice.values()) {
            BigDecimal price = switch (which) {
                case ENTRY -> worth.price();
                case STOP -> worth.atStop();
                case TARGET -> worth.atTarget();
            };
            if (price == null || price.signum() <= 0) continue;
            lines.add(new Line(plan.id().value() + "/" + which.name() + "/product", Kind.IDEA, tick(price),
                    name + which.label() + " bei " + AlertText.price(which.of(levels), levels.currency()), false));
        }
    }

    private static BigDecimal tick(BigDecimal price) {
        return price.setScale(price.compareTo(BigDecimal.ONE) < 0 ? 3 : 2, RoundingMode.HALF_UP);
    }

    /** What is known now; anything new is worked out in the background, then the charts ask again. */
    private Optional<PlanSize> worth(TradePlan plan) {
        Worth known = worths.get(plan.id());
        int version = plan.current().number();
        boolean fresh = known != null && known.version() == version && known.at().isAfter(clock.instant().minus(LASTS));
        if (!fresh && asking.add(plan.id())) {
            try {
                worker.execute(() -> workOut(plan, version, known));
            } catch (RejectedExecutionException programEnds) {
                asking.remove(plan.id());
            }
        }
        return known == null || known.version() != version ? Optional.empty() : Optional.ofNullable(known.size());
    }

    private void workOut(TradePlan plan, int version, Worth before) {
        PlanSize size = null;
        try {
            size = sizes.apply(plan);
        } catch (RuntimeException unknown) {
            LOG.log(System.Logger.Level.DEBUG, "Kurse eines Scheins im Handelsplan nicht berechnet: {0}", unknown.toString());
        }
        worths.put(plan.id(), new Worth(version, size, clock.instant()));
        asking.remove(plan.id());
        if (before == null || before.version() != version || !Objects.equals(before.size(), size)) charts.changed();
    }

    // ---- moving ----

    @Override public void moved(Line line, Instrument instrument, Listing listing, BigDecimal price) {
        int end = line.id().lastIndexOf('/');
        if (end < 0) return;
        PlanId plan = new PlanId(line.id().substring(0, end));
        PlanPrice which = PlanPrice.valueOf(line.id().substring(end + 1));
        moving.put(line.id(), price);
        charts.changed();
        try {
            worker.execute(() -> move(line.id(), plan, which, price));
        } catch (RejectedExecutionException programEnds) {
            moving.remove(line.id());
        }
    }

    private void move(String id, PlanId plan, PlanPrice which, BigDecimal price) {
        try {
            moves.move(plan, which, price);
        } catch (RuntimeException refused) {
            problem.accept(refused.getMessage() == null ? "Der Plan ließ sich nicht ändern." : refused.getMessage());
        } finally {
            moving.remove(id, price);
            charts.changed();
        }
    }

    @Override public void close() {
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
    }
}
