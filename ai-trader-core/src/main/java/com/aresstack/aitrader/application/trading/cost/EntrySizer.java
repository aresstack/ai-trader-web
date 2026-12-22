package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Size a new position before the purchase: the largest quantity whose volume at the ask plus the
 * purchase fee fits the budget, then the planned exits priced for exactly that quantity. A budget
 * that is too small is explained; nothing is decided for the user.
 */
final class EntrySizer {
    private final TariffFees fees;
    private final ExitPlanner exits;

    EntrySizer(TariffFees fees, ExitPlanner exits) {
        this.fees = fees;
        this.exits = exits;
    }

    EntrySizing size(FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity, BigDecimal quantityStep,
                     SalePlanRequest exitRequest) {
        if (ask == null || ask.signum() <= 0) throw new IllegalArgumentException("Ask must be positive.");
        String currency = budget.currency();
        BigDecimal step = quantityStep == null || quantityStep.signum() <= 0 ? BigDecimal.ONE : quantityStep;
        BigDecimal minimum = minimumQuantity == null || minimumQuantity.signum() <= 0 ? step : minimumQuantity;
        List<Finding> findings = new ArrayList<>();

        BigDecimal quantity = floor(budget.amount().divide(ask, 12, RoundingMode.FLOOR), step);
        FeeQuote fee = quote(purchase, quantity.max(minimum), ask, currency);
        boolean feeKnown = fee.total().isPresent();
        if (feeKnown) {
            // Shrink until volume and fee fit, then grow again while one more step still fits.
            for (int round = 0; round < 60 && quantity.signum() > 0; round++) {
                BigDecimal total = quote(purchase, quantity, ask, currency).total().map(Money::amount).orElse(BigDecimal.ZERO);
                if (quantity.multiply(ask).add(total).compareTo(budget.amount()) <= 0) break;
                BigDecimal next = floor(budget.amount().subtract(total).divide(ask, 12, RoundingMode.FLOOR), step);
                quantity = next.compareTo(quantity) < 0 ? next.max(BigDecimal.ZERO) : quantity.subtract(step).max(BigDecimal.ZERO);
            }
            // The shrink above may undershoot; search the boundary up to what the budget buys before fees.
            BigDecimal low = quantity.divide(step, 0, RoundingMode.FLOOR);
            BigDecimal high = budget.amount().divide(ask, 12, RoundingMode.FLOOR).divide(step, 0, RoundingMode.FLOOR);
            while (low.compareTo(high) < 0) {
                BigDecimal middle = low.add(high).add(BigDecimal.ONE).divide(BigDecimal.TWO, 0, RoundingMode.FLOOR);
                if (fits(purchase, middle.multiply(step), ask, budget)) low = middle;
                else high = middle.subtract(BigDecimal.ONE);
            }
            quantity = low.multiply(step);
        } else {
            findings.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Kaufgebühr unbekannt; die Stückzahl ist ohne Kaufkosten gerechnet und kann das Budget überschreiten."));
        }

        if (quantity.compareTo(minimum) < 0) {
            FeeQuote atMinimum = quote(purchase, minimum, ask, currency);
            BigDecimal needed = minimum.multiply(ask).add(atMinimum.total().map(Money::amount).orElse(BigDecimal.ZERO));
            findings.add(Finding.warning(CostCodes.BUDGET_TOO_SMALL, "Das Budget von " + Text.money(budget) + " reicht nicht für die Mindestmenge von "
                    + Text.pieces(minimum) + " Stück: nötig wären " + Text.amount(needed) + " " + currency
                    + (atMinimum.total().isPresent() ? " einschließlich Kaufgebühr" : " zuzüglich unbekannter Kaufgebühr") + ", es fehlen "
                    + Text.amount(needed.subtract(budget.amount())) + " " + currency + "."));
            findings.addAll(atMinimum.notes());
            return new EntrySizing(BigDecimal.ZERO, Money.zero(currency), atMinimum, Optional.empty(), findings);
        }

        FeeQuote purchaseFee = quote(purchase, quantity, ask, currency);
        Money volume = new Money(quantity.multiply(ask), currency);
        findings.addAll(purchaseFee.notes());
        Optional<SalePlan> preview = Optional.empty();
        if (exitRequest != null) {
            // The purchase costs enter the cost basis once.
            BigDecimal cost = volume.amount().add(purchaseFee.total().map(Money::amount).orElse(BigDecimal.ZERO));
            SalePlanRequest sized = new SalePlanRequest(exitRequest.listing(), exitRequest.issuer(), exitRequest.productGroup(),
                    List.of(new FifoLots.Lot("planned-entry", exitRequest.at(), quantity, cost)), List.of(), exitRequest.planned(),
                    exitRequest.stressPrice(), exitRequest.bid(), exitRequest.personalThreshold(), exitRequest.personalOperator(),
                    exitRequest.safetyBuffer(), exitRequest.netTarget(), exitRequest.venue(), exitRequest.grid(), exitRequest.at());
            SalePlan plan = purchaseFee.total().isPresent() ? exits.plan(sized) : withoutNet(exits.plan(sized));
            preview = Optional.of(plan);
            if (!plan.splitFeasible() || plan.targetGap().isPresent() || Finding.anyBlocks(plan.findings())
                    || plan.legs().stream().anyMatch(leg -> Finding.anyBlocks(leg.findings()))) {
                findings.add(Finding.warning(CostCodes.TARGET_MISSED, "Mit " + Text.pieces(quantity)
                        + " Stück gehen die geplanten Ausstiege nicht auf; Einzelheiten stehen in der Ausstiegsvorschau. Die Entscheidung bleibt bei dir."));
            }
        }
        return new EntrySizing(quantity, volume, purchaseFee, preview, findings);
    }

    private boolean fits(FeeRequest purchase, BigDecimal quantity, BigDecimal ask, Money budget) {
        if (quantity.signum() <= 0) return true;
        Optional<Money> total = quote(purchase, quantity, ask, budget.currency()).total();
        return total.isPresent() && quantity.multiply(ask).add(total.get().amount()).compareTo(budget.amount()) <= 0;
    }

    /** With an unknown purchase fee the cost basis is incomplete, so no result of the exits is a net result. */
    private static SalePlan withoutNet(SalePlan plan) {
        List<SaleLeg> legs = plan.legs().stream().map(leg -> new SaleLeg(leg.state(), leg.quantity(), leg.price(), leg.grossVolume(),
                leg.distanceToThreshold(), leg.meetsTariff(), leg.meetsPersonalTarget(), leg.fee(), leg.costBasis(), leg.grossResult(),
                Optional.empty(), leg.findings())).toList();
        List<Finding> findings = new ArrayList<>(plan.findings());
        findings.removeIf(finding -> finding.code().equals(CostCodes.TARGET_MISSED));
        findings.add(Finding.warning(Finding.Codes.FEE_UNKNOWN, "Kaufgebühr unbekannt: der Einstand ist unvollständig, Nettoergebnis und Zielprüfung bleiben offen."));
        return new SalePlan(legs, plan.remainingQuantity(), plan.remainderAtBid(), plan.remainderAtStress(), plan.realisedGross(),
                plan.totalGross(), Optional.empty(), Optional.empty(), plan.missingQuantity(), plan.alternatives(), findings, plan.tariffVersion());
    }

    private FeeQuote quote(FeeRequest purchase, BigDecimal quantity, BigDecimal ask, String currency) {
        return fees.quote(new FeeRequest(purchase.broker(), purchase.depotModel(), purchase.venue(), purchase.issuer(), purchase.productGroup(),
                purchase.side(), purchase.orderType(), quantity, new Money(quantity.multiply(ask), currency), purchase.at(), purchase.execution()));
    }

    private static BigDecimal floor(BigDecimal quantity, BigDecimal step) {
        return quantity.divide(step, 0, RoundingMode.FLOOR).multiply(step);
    }
}
