package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * One simulated position while it is being built. All figures are derived from its fills, so a
 * stored open position can be continued after a restart without a second source of truth.
 *
 * <p>Lots, stake and average price are in the currency the position is traded in, because the exit
 * rules compare them with prices; results are in the currency of the {@link Books}.
 */
final class TradeDraft {
    final String id;
    final ObservationId observation;
    final PlanId plan;
    final List<VirtualFill> entries = new ArrayList<>();
    final List<VirtualFill> exits = new ArrayList<>();
    final List<Finding> findings = new ArrayList<>();
    /** Net result in the currency of the books had the unproven limit filled; {@code null} when no limit was touched or the fee is unknown. */
    BigDecimal favourable;

    TradeDraft(String id, ObservationId observation, PlanId plan) {
        this.id = id;
        this.observation = observation;
        this.plan = plan;
    }

    static TradeDraft of(SimulatedTrade stored) {
        TradeDraft draft = new TradeDraft(stored.id(), stored.observation().orElse(null), stored.planId().orElse(null));
        draft.entries.addAll(stored.entries());
        draft.exits.addAll(stored.exits());
        draft.findings.addAll(stored.findings());
        draft.favourable = stored.favourable().map(Money::amount).orElse(null);
        return draft;
    }

    void note(Finding finding) {
        if (!findings.contains(finding)) findings.add(finding);
    }

    static boolean filled(VirtualFill fill) {
        return fill.certainty() == VirtualFill.Certainty.FILLED;
    }

    BigDecimal bought() {
        return entries.stream().filter(TradeDraft::filled).map(VirtualFill::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    BigDecimal openQuantity() {
        return bought().subtract(exits.stream().filter(TradeDraft::filled).map(VirtualFill::quantity).reduce(BigDecimal.ZERO, BigDecimal::add));
    }

    boolean entered() {
        return bought().signum() > 0;
    }

    boolean closed() {
        return entered() && openQuantity().signum() == 0;
    }

    boolean limitUnproven() {
        return exits.stream().anyMatch(fill -> fill.certainty() == VirtualFill.Certainty.INDETERMINATE);
    }

    boolean partialTaken() {
        return exits.stream().anyMatch(fill -> filled(fill) && fill.intent() == OrderIntent.PARTIAL_PROFIT);
    }

    static BigDecimal volume(List<VirtualFill> fills) {
        return fills.stream().filter(TradeDraft::filled).map(fill -> fill.quantity().multiply(fill.price())).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Fees of the filled orders; empty as soon as one of them is unknown. */
    static Optional<BigDecimal> fees(List<VirtualFill> fills) {
        BigDecimal sum = BigDecimal.ZERO;
        for (VirtualFill fill : fills) {
            if (!filled(fill)) continue;
            Optional<Money> total = fill.fee() == null ? Optional.empty() : fill.fee().total();
            if (total.isEmpty()) return Optional.empty();
            sum = sum.add(total.get().amount());
        }
        return Optional.of(sum);
    }

    /** Purchase volume plus purchase fees; without known fees the volume alone. */
    BigDecimal stake() {
        return volume(entries).add(fees(entries).orElse(BigDecimal.ZERO));
    }

    /** The purchases as open lots, purchase fees included where they are known. */
    List<FifoLots.Lot> lots() {
        List<FifoLots.Lot> lots = new ArrayList<>();
        for (VirtualFill fill : entries) {
            if (!filled(fill)) continue;
            BigDecimal fee = fill.fee() == null ? BigDecimal.ZERO : fill.fee().total().map(Money::amount).orElse(BigDecimal.ZERO);
            lots.add(new FifoLots.Lot(fill.id(), fill.time(), fill.quantity(), fill.quantity().multiply(fill.price()).add(fee)));
        }
        return lots;
    }

    BigDecimal averageEntry() {
        return volume(entries).divide(bought(), MathContext.DECIMAL64);
    }

    Instant entryTime() {
        return entries.stream().filter(TradeDraft::filled).map(VirtualFill::time).findFirst().orElse(null);
    }

    Instant lastExitTime() {
        Instant last = null;
        for (VirtualFill fill : exits) {
            if (filled(fill)) last = fill.time();
        }
        return last;
    }

    /**
     * The position as it stands.
     *
     * @param bars   series the position was traded on, for the moves after the entry
     * @param upTo   newest moment the run has seen
     * @param books  currency the results are in, and the exchange rates of the days between
     */
    SimulatedTrade toTrade(BarSeries bars, Instant upTo, Books books) {
        String currency = books.currency();
        List<Finding> all = new ArrayList<>(findings);
        if (!entered()) {
            return new SimulatedTrade(id, Optional.ofNullable(observation), Optional.ofNullable(plan), SimulatedTrade.Outcome.NO_ENTRY,
                    entries, exits, null, null, null, null, null, null, all);
        }
        // A sale at a bar's open ends the position before that bar's range; its own price still counts.
        List<BigDecimal> salePrices = exits.stream().filter(TradeDraft::filled).map(VirtualFill::price).toList();
        Optional<BigDecimal[]> excursion = ReplayMarket.excursion(bars, entryTime(), closed() ? lastExitTime() : null, averageEntry(), salePrices);
        if (excursion.isEmpty()) {
            all.add(Finding.info(ReplayMarket.COVERAGE_MISSING, "Nach dem Einstieg liegt kein Kurs vor: ungünstigste und günstigste Bewegung sind nicht belegt."));
        }
        Optional<BigDecimal> adverse = excursion.map(move -> move[0]);
        Optional<BigDecimal> favourableMove = excursion.map(move -> move[1]);
        if (!closed() && Finding.contains(all, ProductLife.ENDED_UNVALUED)) {
            return new SimulatedTrade(id, Optional.ofNullable(observation), Optional.ofNullable(plan), SimulatedTrade.Outcome.INDETERMINATE,
                    entries, exits, null, null, null, adverse, favourableMove, null, all);
        }
        if (!closed()) {
            return new SimulatedTrade(id, Optional.ofNullable(observation), Optional.ofNullable(plan), SimulatedTrade.Outcome.OPEN,
                    entries, exits, null, null, Optional.ofNullable(favourable).map(amount -> new Money(amount, currency)),
                    adverse, favourableMove, null, all);
        }
        Optional<BigDecimal> net = books.net(entries, exits);
        if (net.isEmpty()) {
            all.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Gebühr unbekannt: kein Nettoergebnis. Vor Kosten "
                    + books.volume(exits).subtract(books.volume(entries)).toPlainString() + " " + currency + "."));
            return new SimulatedTrade(id, Optional.ofNullable(observation), Optional.ofNullable(plan), SimulatedTrade.Outcome.INDETERMINATE,
                    entries, exits, null, null, null, adverse, favourableMove, null, all);
        }
        if (limitUnproven()) {
            // The limit may or may not have filled: the continued path is the cautious result, the limit the favourable one.
            return new SimulatedTrade(id, Optional.ofNullable(observation), Optional.ofNullable(plan), SimulatedTrade.Outcome.INDETERMINATE,
                    entries, exits, null, net.map(amount -> new Money(amount, currency)),
                    Optional.ofNullable(favourable).map(amount -> new Money(amount, currency)), adverse, favourableMove, null, all);
        }
        books.split(entries, exits).ifPresent(split -> all.add(CurrencyNotes.effect(new Money(split.price(), currency),
                new Money(split.exchange(), currency), books.foreign())));
        SimulatedTrade.Outcome outcome = net.get().signum() > 0 ? SimulatedTrade.Outcome.WIN
                : net.get().signum() < 0 ? SimulatedTrade.Outcome.LOSS : SimulatedTrade.Outcome.NEUTRAL;
        return new SimulatedTrade(id, Optional.ofNullable(observation), Optional.ofNullable(plan), outcome, entries, exits,
                net.map(amount -> new Money(amount, currency)), null, null, adverse, favourableMove, null, all);
    }
}
