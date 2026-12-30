package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.trading.strategy.StrategyAnalysis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategyEvaluation;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * What the exit rules of a trade plan say about pieces that are held. A rule about the course reads the prices of the
 * share the plan was made for, the way the strategies are checked; one about money reads those of what is held. A plan
 * without prices of its own knows only the latter.
 *
 * <p>Thread-safe. It reads bars, so it is not for a thread that must not wait.
 */
public final class PlanExits {
    private static final ZoneId DEFAULT_ZONE = ZoneId.of("Europe/Berlin");
    private static final Duration BAR_CACHE = Duration.ofSeconds(30);
    /** What the user has won or lost, not where the share stands. */
    private static final Set<String> MONEY = Set.of(StrategyIds.E1_PARTIAL_PROFIT, StrategyIds.E4_MONEY_STOP, StrategyIds.E4_PERCENT_STOP);

    /**
     * Pieces somebody holds.
     *
     * @param listing  venue their price comes from
     * @param cost     what one piece cost, in {@code currency}
     * @param currency currency of the account
     */
    public record Held(Listing listing, Instant since, BigDecimal cost, String currency, BigDecimal quantity) {
        public Held {
            Objects.requireNonNull(listing, "listing");
            Objects.requireNonNull(since, "since");
            Objects.requireNonNull(cost, "cost");
            Objects.requireNonNull(quantity, "quantity");
        }
    }

    /** @param nextCheck when the next rule has its say, whatever the price does */
    public record Said(List<ExitSignal> signals, Optional<Instant> nextCheck, List<Finding> findings) {
    }

    /** The prices a rule reads, with the position in the same currency. */
    private record Basis(Listing listing, StrategyContext.Position position) {
    }

    private record CachedBars(BarSeries series, Instant loadedAt) {
    }

    private final TradingEnvironment environment;
    private final TradingData data;
    private final StrategyAnalysis strategies;
    private final Map<String, Map<ObservationId, Observation>> known = new HashMap<>();
    private final Map<String, CachedBars> bars = new HashMap<>();

    public PlanExits(TradingEnvironment environment, TradingData data, StrategyAnalysis strategies) {
        this.environment = Objects.requireNonNull(environment, "environment");
        this.data = Objects.requireNonNull(data, "data");
        this.strategies = Objects.requireNonNull(strategies, "strategies");
    }

    /** @param key tells these pieces from others the same plan led to, so that what was observed goes on */
    public Said evaluate(String key, TradePlan plan, Held held) {
        Instant now = environment.clock().instant();
        List<Finding> findings = new ArrayList<>();
        List<StrategySpec> rules = new ArrayList<>(plan.current().exits());
        if (rules.stream().noneMatch(spec -> spec.strategyId().equals(StrategyIds.E5_THESIS_AND_DEADLINE))) {
            strategies.defaults(StrategyIds.E5_THESIS_AND_DEADLINE).ifPresent(rules::add);
        }
        Basis pieces = pieces(held), share = share(plan, held);
        if (pieces == null) {
            findings.add(Finding.warning(Finding.Codes.DATA_MISSING, "Der Wechselkurs für " + held.listing().currency() + " fehlt; Regeln über den Gewinn oder Verlust ruhen."));
        }
        Map<ObservationId, Observation> remembered;
        synchronized (this) {
            remembered = new LinkedHashMap<>(known.getOrDefault(key, Map.of()));
        }
        Map<ObservationId, ExitSignal> signals = new LinkedHashMap<>();
        Instant nextCheck = null;
        for (StrategySpec spec : rules) {
            if (StrategyIds.E6_PRIORITY.equals(spec.strategyId())) continue;
            Basis basis = share == null || MONEY.contains(spec.strategyId()) ? pieces : share;
            if (basis == null) continue;
            BarSeries series = bars(basis.listing(), spec.signalInterval(), held.since(), now);
            StrategyEvaluation evaluation = strategies.evaluate(spec, new StrategyContext(series, Optional.empty(), Optional.of(plan),
                    Optional.of(basis.position()), List.copyOf(remembered.values()), data.calendar(basis.listing().exchangeId()), now));
            for (Observation observation : evaluation.observations()) {
                remembered.put(observation.id(), observation);
                if (observation.state() == Observation.State.WATCHING && observation.endsAt() != null && observation.endsAt().isAfter(now)
                        && (nextCheck == null || observation.endsAt().isBefore(nextCheck))) {
                    nextCheck = observation.endsAt();
                }
            }
            evaluation.findings().stream().filter(finding -> finding.severity() != Finding.Severity.INFO && !findings.contains(finding)).forEach(findings::add);
            for (StrategySignal signal : evaluation.signals()) signals.put(signal.observation(), exit(plan.id(), spec, signal, held.quantity()));
        }
        synchronized (this) {
            known.put(key, remembered);
        }
        return new Said(List.copyOf(signals.values()), Optional.ofNullable(nextCheck), List.copyOf(findings));
    }

    /** Everything else that was observed is forgotten. */
    public synchronized void retain(Collection<String> keys) {
        known.keySet().retainAll(keys);
    }

    /** When the pieces were bought, as far as the plan can tell: when it named them. */
    public static Instant since(TradePlan plan) {
        return plan.versions().stream().filter(version -> version.product().isPresent()).findFirst().orElse(plan.current()).createdAt();
    }

    /** The pieces themselves, their cost in the currency of their venue; {@code null} without a rate. */
    private Basis pieces(Held held) {
        BigDecimal stake = held.cost().multiply(held.quantity());
        String venue = held.listing().currency(), account = held.currency();
        if (venue.isBlank() || account.isBlank() || venue.equalsIgnoreCase(account)) {
            return new Basis(held.listing(), new StrategyContext.Position(held.since(), held.cost(), held.quantity(), stake));
        }
        BigDecimal rate = data.fxRate(account, venue).known().filter(found -> found.signum() > 0).orElse(null);
        if (rate == null) return null;
        // Counted in units worth one of the account's currency, the loss comes out in that currency at any price of the venue.
        return new Basis(held.listing(), new StrategyContext.Position(held.since(), held.cost().multiply(rate, MathContext.DECIMAL64),
                held.quantity().divide(rate, MathContext.DECIMAL64), stake));
    }

    /** The share at the prices of the plan; {@code null} for a plan without any. */
    private Basis share(TradePlan plan, Held held) {
        PlanLevels levels = plan.current().levels().orElse(null);
        Listing venue = levels == null ? null : PlanSizes.venue(data.listings(plan.underlyingInstrument()), levels).orElse(null);
        return venue == null ? null : new Basis(venue, new StrategyContext.Position(held.since(), levels.entry(), held.quantity(), null));
    }

    private static ExitSignal exit(PlanId plan, StrategySpec spec, StrategySignal signal, BigDecimal total) {
        BigDecimal quantity = null;
        if (signal.intent() == OrderIntent.PARTIAL_PROFIT) {
            BigDecimal fraction = spec.parameters().getOrDefault("fractionPercent", BigDecimal.valueOf(50));
            quantity = total.multiply(fraction).divide(BigDecimal.valueOf(100), 0, RoundingMode.DOWN).max(BigDecimal.ONE);
        }
        return new ExitSignal(plan, signal.observation(), signal.strategyId(), signal.intent(), quantity, signal.confirmedAt(),
                signal.type() == StrategySignal.Type.EXIT, signal.explanation(), signal.findings());
    }

    private BarSeries bars(Listing listing, AggregationPeriod period, Instant since, Instant now) {
        String key = listing.id().value() + '|' + period;
        synchronized (this) {
            CachedBars cached = bars.get(key);
            if (cached != null && Duration.between(cached.loadedAt(), now).compareTo(BAR_CACHE) < 0 && !now.isBefore(cached.loadedAt())) return cached.series();
        }
        int warmUp = period == AggregationPeriod.ONE_DAY ? 120 : 10;
        BarSeries series = data.bars(listing, new HistoryRequest(LocalDate.ofInstant(since, DEFAULT_ZONE).minusDays(warmUp), period));
        synchronized (this) {
            bars.put(key, new CachedBars(series, now));
        }
        return series;
    }
}
