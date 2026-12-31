package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.alerts.sources.PositionAlarms;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.position.PositionRange.Mark;
import com.aresstack.aitrader.application.trading.position.PositionRange.Origin;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Finds out where a position is to be sold: from its trade plan, from the user's waiting orders and from their alarms.
 * Of several stops the one the price comes to first counts, of several targets the nearest. An alarm nobody has called a
 * stop counts as one only while there is no other.
 */
public final class PositionMarks {
    /** In front of the key of a stop the trade ideas have proposed for whatever is held on a share. */
    private static final String PROPOSED = "idee:position:";
    /** Alarms of the plan stand at its own prices, the one before a barrier is no decision to sell. */
    private static final List<String> OTHERS = List.of("plan:", "knockout:");

    private final CurrencyRates rates;

    public PositionMarks(CurrencyRates rates) {
        this.rates = Objects.requireNonNull(rates, "rates");
    }

    /**
     * The plan a position came from; empty for none. One that names what is held comes before one in which nothing had
     * been chosen yet, one still running before one that is over, a newer one before an older one.
     *
     * @param subject the share behind what is held, or the same again
     */
    public static Optional<TradePlan> plan(Collection<TradePlan> plans, InstrumentRef held, InstrumentRef subject) {
        Predicate<TradePlan> named = plan -> plan.current().product().isPresent();
        return plans.stream().filter(plan -> plan.current().state() != ThesisState.CLOSED)
                .filter(plan -> plan.current().product().map(held::sameInstrument).orElseGet(() -> plan.underlyingInstrument().sameInstrument(subject)))
                .min(Comparator.comparing((TradePlan plan) -> !named.test(plan)).thenComparing(plan -> plan.current().state())
                        .thenComparing(plan -> plan.current().createdAt(), Comparator.reverseOrder()));
    }

    /**
     * @param product how it stands when it is a warrant or a certificate; {@code null} for a share and while nobody knows
     * @param plan    the plan it came from; {@code null} for none
     * @param alerts  every alarm the user has
     */
    public PositionRange range(OwnPosition position, ProductSituation product, TradePlan plan, Collection<Alert> alerts, Instant now) {
        // The prices of a plan are those of its share; beside a warrant of which nobody knows the share yet they say nothing.
        boolean foreign = product == null && plan != null && !plan.underlyingInstrument().sameInstrument(InstrumentRef.of(position.instrument()));
        PlanLevels levels = plan == null || foreign ? null : plan.current().levels().orElse(null);
        Frame frame = new Frame(position, product, levels);
        List<Mark> stops = new ArrayList<>(), targets = new ArrayList<>(), loose = new ArrayList<>();
        String venue = position.listing() == null ? position.currency() : position.listing().currency();
        // The price of the share when a warrant was bought is written nowhere but in the plan.
        BigDecimal entry = frame.underlying ? null : frame.ofHeld(position.entry(), venue);
        if (levels != null) {
            BigDecimal from = frame.ofShare(levels.entry(), levels.currency());
            add(stops, frame.ofShare(levels.stop(), levels.currency()), Origin.PLAN, from);
            add(targets, frame.ofShare(levels.target(), levels.currency()), Origin.PLAN, from);
            if (entry == null) entry = frame.ofShare(levels.entry(), levels.currency());
        }
        if (entry == null && !frame.underlying) entry = frame.ofHeld(position.cost(), position.currency());
        add(stops, frame.ofHeld(position.stop(), venue), Origin.ORDER, null);
        add(targets, frame.ofHeld(position.target(), venue), Origin.ORDER, null);
        for (Alert alert : alerts) {
            if (!(alert.condition() instanceof PriceCondition condition) || alert.instrument() == null || alert.proposed()) continue;
            // One that was switched off counts for nothing; one that has gone off says that the price has been there.
            if (!alert.on() && alert.last() == null || OTHERS.stream().anyMatch(alert.key()::startsWith)) continue;
            InstrumentRef about = InstrumentRef.of(alert.instrument());
            BigDecimal price = frame.of(alert.instrument().id(), about, condition.price(), alert.currency());
            if (price == null) continue;
            BigDecimal from = frame.of(alert.instrument().id(), about, alert.createdPrice(), alert.currency());
            Optional<PositionAlarms.Position> marked = PositionAlarms.of(alert);
            if (marked.isPresent()) {
                boolean own = Objects.equals(marked.get().practice(), position.practice()) && marked.get().instrumentId().equals(position.instrument().id());
                if (own) add(PositionAlarms.stop(alert) ? stops : targets, price, Origin.ALARM, from);
            } else if (alert.key().startsWith(PROPOSED)) {
                add(stops, price, Origin.ALARM, from);
            } else if (alert.armed(now) && frame.now != null && (frame.rising ? price.compareTo(frame.now) < 0 : price.compareTo(frame.now) > 0)) {
                add(loose, price, Origin.ALARM, from);
            }
        }
        return new PositionRange(first(stops.isEmpty() ? loose : stops, !frame.rising), frame.now, first(targets, frame.rising), entry, frame.currency,
                frame.rising, frame.underlying);
    }

    private static void add(List<Mark> marks, BigDecimal price, Origin origin, BigDecimal from) {
        if (price != null && price.signum() > 0) marks.add(new Mark(price, origin, from));
    }

    /** The lowest or the highest; of two at the same price the plan speaks first. */
    private static Mark first(List<Mark> marks, boolean lowest) {
        Comparator<Mark> price = Comparator.comparing(Mark::price);
        return marks.stream().min((lowest ? price : price.reversed()).thenComparing(Mark::origin)).orElse(null);
    }

    /** The price a position is looked at by, and how others are carried over to it. */
    private final class Frame {
        private final OwnPosition position;
        private final ProductSituation product;
        private final boolean underlying, rising;
        private final String currency;
        private final BigDecimal now;

        Frame(OwnPosition position, ProductSituation product, PlanLevels levels) {
            this.position = position;
            this.product = product;
            underlying = product != null && product.underlying().isPresent();
            // Its own price rises for a put as well when it does what it was bought for.
            rising = !underlying || product.link().type().gainsWhenUnderlyingRises();
            String venue = position.listing() == null ? position.currency() : position.listing().currency();
            currency = underlying ? product.underlyingCurrency() : product == null && levels != null ? levels.currency() : venue;
            now = underlying ? product.underlying().get() : converted(position.price(), venue, currency);
        }

        BigDecimal of(String id, InstrumentRef about, BigDecimal price, String from) {
            if (price == null) return null;
            if (id.equals(position.instrument().id()) || about.sameInstrument(InstrumentRef.of(position.instrument()))) return ofHeld(price, from);
            boolean share = product != null && (id.equals(product.link().subject().id()) || about.sameInstrument(InstrumentRef.of(product.link().subject())));
            return share ? ofShare(price, from) : null;
        }

        /** A price of what moves the position. */
        BigDecimal ofShare(BigDecimal price, String from) {
            return product != null && !underlying ? null : converted(price, from, currency);
        }

        /** A price of what is held. */
        BigDecimal ofHeld(BigDecimal price, String from) {
            if (!underlying) return converted(price, from, currency);
            BigDecimal piece = converted(price, from, product.currency());
            return piece == null ? null : product.underlyingAt(piece, product.today()).orElse(null);
        }
    }

    /** A price in another currency; points stay what they are; {@code null} without a rate. */
    public BigDecimal converted(BigDecimal price, String from, String to) {
        if (price == null) return null;
        Optional<CurrencyUnit> have = CurrencyUnit.of(from), want = CurrencyUnit.of(to);
        if (have.isEmpty() || want.isEmpty() || have.equals(want)) return price;
        return rates.rate(have.get().code(), want.get().code()).map(rate -> AlertText.rounded(rate.convert(price))).orElse(null);
    }
}
