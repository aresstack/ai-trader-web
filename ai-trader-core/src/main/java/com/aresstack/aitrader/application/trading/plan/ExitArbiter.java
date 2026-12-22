package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.plan.ExitDecision;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Decides between competing exit signals for the same pieces. Holdings come first: without a
 * reconciled position there is no draft at all. Then the intent's rank decides, earlier
 * confirmation first among equals. The result is at most one sell draft; it reserves nothing and
 * is never sent anywhere.
 */
final class ExitArbiter {
    private ExitArbiter() {
    }

    /** A review or a warning informs the user but never becomes a sell draft on its own. */
    static boolean reviewOnly(ExitSignal signal) {
        return !signal.forced() && (signal.intent() == OrderIntent.TIME_EXIT || signal.intent() == OrderIntent.PATTERN_EXIT
                || signal.intent() == OrderIntent.PRODUCT_TERMINATION);
    }

    static final Comparator<ExitSignal> RANK = Comparator.comparingInt((ExitSignal signal) -> signal.intent().priority())
            .thenComparing(ExitSignal::confirmedAt);

    /**
     * @param active  the signal behind the sell draft that already exists for these pieces; {@code null} for none
     * @param listing where the draft would sell; {@code null} when no listing is known
     * @param bid     executable bid, used as the limit of a sale that is not risk-reducing
     */
    static ExitDecision decide(PlanId plan, List<ExitSignal> signals, ExitSignal active, Holdings holdings, Listing listing,
                               Sourced<BigDecimal> bid, TradingMode mode, Instant now) {
        List<Finding> findings = new ArrayList<>();
        List<ExitSignal> ranked = new ArrayList<>(signals);
        if (active != null && ranked.stream().noneMatch(signal -> same(signal, active))) ranked.add(active);
        ranked.sort(RANK);
        Optional<ExitSignal> winner = ranked.stream().filter(signal -> !reviewOnly(signal)).findFirst();
        boolean review = winner.isEmpty();
        if (review) winner = ranked.stream().findFirst();
        // An existing draft of equal or higher rank keeps the pieces; a later signal does not replace it.
        if (active != null && winner.isPresent() && !reviewOnly(active)
                && active.intent().priority() <= winner.get().intent().priority()) {
            winner = Optional.of(active);
        }
        ExitSignal chosen = winner.orElse(null);
        List<ExitSignal> superseded = ranked.stream().filter(signal -> chosen == null || !same(signal, chosen)).toList();
        boolean ambiguous = ambiguous(ranked, findings);
        if (chosen == null) return new ExitDecision(holdings, Optional.empty(), Optional.empty(), superseded, ambiguous, findings);
        findings.addAll(chosen.findings());
        if (review) {
            return new ExitDecision(holdings, winner, Optional.empty(), superseded, ambiguous, findings);
        }
        Optional<PlannedOrder> draft = draft(plan, chosen, holdings, listing, bid, mode, now, findings);
        return new ExitDecision(holdings, winner, draft, superseded, ambiguous, findings);
    }

    private static boolean same(ExitSignal a, ExitSignal b) {
        return a.observation() != null && b.observation() != null ? a.observation().equals(b.observation()) : a.equals(b);
    }

    /** A risk signal and a profit signal confirmed at the same moment: the order inside the bar is unknown. */
    private static boolean ambiguous(List<ExitSignal> ranked, List<Finding> findings) {
        for (int a = 0; a < ranked.size(); a++) {
            for (int b = a + 1; b < ranked.size(); b++) {
                ExitSignal first = ranked.get(a);
                ExitSignal second = ranked.get(b);
                if (!first.confirmedAt().equals(second.confirmedAt()) || first.intent().riskReducing() == second.intent().riskReducing()) continue;
                findings.add(Finding.warning(Finding.Codes.INTRABAR_AMBIGUOUS, first.intent().label() + " und " + second.intent().label()
                        + " fallen in dieselbe Kerze; die Reihenfolge ist unbekannt. Konservativer Ausgang: " + first.intent().label()
                        + " zuerst. Günstiger Ausgang: " + second.intent().label() + " zuerst."));
                return true;
            }
        }
        return false;
    }

    private static Optional<PlannedOrder> draft(PlanId plan, ExitSignal signal, Holdings holdings, Listing listing, Sourced<BigDecimal> bid,
                                                TradingMode mode, Instant now, List<Finding> findings) {
        if (holdings == null || holdings.status() != Holdings.Status.RECONCILED) {
            String note = holdings == null || holdings.note().isBlank() ? "" : " " + holdings.note();
            findings.add(Finding.blocking(Finding.Codes.HOLDINGS_UNRELIABLE, "Der Bestand ist nicht abgeglichen; kein Verkaufsentwurf."
                    + note + " Bestand und offene Orders direkt beim Broker prüfen."));
            return Optional.empty();
        }
        BigDecimal free = holdings.free().orElse(BigDecimal.ZERO);
        if (free.signum() <= 0) {
            findings.add(holdings.total().signum() == 0
                    ? Finding.info(Finding.Codes.OVERSELL, "Kein Bestand mehr vorhanden; kein Verkaufsentwurf.")
                    : Finding.blocking(Finding.Codes.OVERSELL, "Alle " + holdings.total().toPlainString()
                    + " Stücke sind bereits durch offene Verkaufsorders reserviert; keine zweite Order für dieselben Stücke."));
            return Optional.empty();
        }
        BigDecimal quantity = signal.quantity() == null ? free : signal.quantity().min(free);
        if (signal.quantity() != null && signal.quantity().compareTo(free) > 0) {
            findings.add(Finding.warning(Finding.Codes.OVERSELL, "Verlangt sind " + signal.quantity().toPlainString() + " Stück, frei sind "
                    + free.toPlainString() + "; der Entwurf ist auf die freien Stücke begrenzt."));
        }
        if (quantity.signum() <= 0 || listing == null) {
            if (listing == null) findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Kein Handelsplatz für den Verkaufsentwurf bekannt."));
            return Optional.empty();
        }
        OrderDraft order;
        if (signal.intent().riskReducing()) {
            // A risk-reducing sale waits for nothing: no limit to miss, no cost check in the way.
            order = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.MARKET, quantity).build();
        } else {
            Optional<BigDecimal> limit = bid == null ? Optional.empty() : bid.fresh();
            if (limit.isEmpty() || limit.get().signum() <= 0) {
                findings.add(Finding.warning(Finding.Codes.DATA_STALE, "Kein frischer Geldkurs; für " + signal.intent().label()
                        + " wird kein Limit vorgeschlagen."));
                return Optional.empty();
            }
            order = OrderDraft.builder(listing, OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, quantity).limit(limit.get()).build();
        }
        String key = signal.observation() != null ? signal.observation().value() : signal.intent().name() + ':' + signal.confirmedAt().getEpochSecond();
        return Optional.of(new PlannedOrder("exit:" + plan.value() + ':' + key, plan, holdings.account(), order, signal.intent(), mode,
                signal.strategyId(), now));
    }
}
