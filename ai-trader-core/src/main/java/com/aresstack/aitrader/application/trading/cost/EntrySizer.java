package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyNotes;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Size a new position before the purchase: the largest quantity whose volume at the ask plus the
 * purchase fee fits the budget, then the planned exits priced for exactly that quantity. A budget
 * that is too small is explained; nothing is decided for the user.
 *
 * <p>Volume and fee are in the currency of the budget, converted at one rate when the venue quotes in
 * another one; the exits stay in the currency of their prices.
 */
final class EntrySizer {
    private final TariffFees fees;
    private final ExitPlanner exits;

    EntrySizer(TariffFees fees, ExitPlanner exits) {
        this.fees = fees;
        this.exits = exits;
    }

    /** An ask and what pieces at it cost in the currency of the budget. */
    private record Price(BigDecimal ask, ExchangeRate rate, String currency) {
        BigDecimal unit() {
            return rate == null ? ask : rate.convert(ask);
        }

        /** What a quantity costs, in cents once it is converted, as a bank books it. */
        BigDecimal of(BigDecimal quantity) {
            BigDecimal volume = quantity.multiply(ask);
            return rate == null ? volume : rate.convert(volume).setScale(2, RoundingMode.HALF_UP);
        }
    }

    EntrySizing size(Listing listing, FeeRequest purchase, BigDecimal quoted, Money budget, BigDecimal minimumQuantity, BigDecimal quantityStep,
                     SalePlanRequest exitRequest) {
        if (quoted == null || quoted.signum() <= 0) throw new IllegalArgumentException("Ask must be positive.");
        String currency = budget.currency();
        String traded = listing == null ? currency : Exchange.unit(listing);
        LocalDate day = fees.day(purchase.at());
        Optional<ExchangeRate> rate = traded.equals(currency) ? Optional.empty() : fees.exchange().rate(traded, currency, day);
        if (rate.isEmpty() && !traded.equals(currency)) {
            String reason = fees.exchange().missing(traded, currency, day);
            return new EntrySizing(BigDecimal.ZERO, Money.zero(currency), FeeQuote.unknown(fees.tariff().version(), "Ohne Ordervolumen in " + currency + " keine Gebühr."),
                    Optional.empty(), List.of(CurrencyNotes.missing("Die Stückzahl für " + Text.money(budget) + " ist nicht berechenbar, der Kurs steht in "
                    + traded + ". " + reason)));
        }
        Price ask = new Price(quoted, rate.orElse(null), currency);
        BigDecimal step = quantityStep == null || quantityStep.signum() <= 0 ? BigDecimal.ONE : quantityStep;
        BigDecimal minimum = minimumQuantity == null || minimumQuantity.signum() <= 0 ? step : minimumQuantity;
        List<Finding> findings = new ArrayList<>();
        rate.filter(found -> !found.same()).map(CurrencyNotes::converted).ifPresent(findings::add);

        BigDecimal quantity = floor(budget.amount().divide(ask.unit(), 12, RoundingMode.FLOOR), step);
        FeeQuote fee = quote(purchase, quantity.max(minimum), ask);
        boolean feeKnown = fee.total().isPresent();
        if (feeKnown) {
            // Shrink until volume and fee fit, then grow again while one more step still fits.
            for (int round = 0; round < 60 && quantity.signum() > 0; round++) {
                BigDecimal total = quote(purchase, quantity, ask).total().map(Money::amount).orElse(BigDecimal.ZERO);
                if (ask.of(quantity).add(total).compareTo(budget.amount()) <= 0) break;
                BigDecimal next = floor(budget.amount().subtract(total).divide(ask.unit(), 12, RoundingMode.FLOOR), step);
                quantity = next.compareTo(quantity) < 0 ? next.max(BigDecimal.ZERO) : quantity.subtract(step).max(BigDecimal.ZERO);
            }
            // The shrink above may undershoot; search the boundary up to what the budget buys before fees.
            BigDecimal low = quantity.divide(step, 0, RoundingMode.FLOOR);
            BigDecimal high = budget.amount().divide(ask.unit(), 12, RoundingMode.FLOOR).divide(step, 0, RoundingMode.FLOOR);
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
            FeeQuote atMinimum = quote(purchase, minimum, ask);
            BigDecimal needed = ask.of(minimum).add(atMinimum.total().map(Money::amount).orElse(BigDecimal.ZERO));
            findings.add(Finding.warning(CostCodes.BUDGET_TOO_SMALL, "Das Budget von " + Text.money(budget) + " reicht nicht für die Mindestmenge von "
                    + Text.pieces(minimum) + " Stück: nötig wären " + Text.amount(needed) + " " + currency
                    + (atMinimum.total().isPresent() ? " einschließlich Kaufgebühr" : " zuzüglich unbekannter Kaufgebühr") + ", es fehlen "
                    + Text.amount(needed.subtract(budget.amount())) + " " + currency + "."));
            findings.addAll(atMinimum.notes());
            return new EntrySizing(BigDecimal.ZERO, Money.zero(currency), atMinimum, Optional.empty(), findings);
        }

        FeeQuote purchaseFee = quote(purchase, quantity, ask);
        Money volume = new Money(ask.of(quantity), currency);
        findings.addAll(purchaseFee.notes());
        Optional<SalePlan> preview = Optional.empty();
        String sold = exitRequest == null ? currency : ExitPlanner.currency(exitRequest);
        Optional<ExchangeRate> back = sold.equals(currency) ? Optional.empty() : fees.exchange().rate(currency, sold, day);
        if (back.isEmpty() && !sold.equals(currency)) {
            findings.add(CurrencyNotes.missing("Die geplanten Ausstiege sind nicht gerechnet. " + fees.exchange().missing(currency, sold, day)));
        } else if (exitRequest != null) {
            // The purchase costs enter the cost basis once.
            BigDecimal paid = volume.amount().add(purchaseFee.total().map(Money::amount).orElse(BigDecimal.ZERO));
            BigDecimal cost = back.map(found -> found.convert(paid).setScale(2, RoundingMode.HALF_UP)).orElse(paid);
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

    private boolean fits(FeeRequest purchase, BigDecimal quantity, Price ask, Money budget) {
        if (quantity.signum() <= 0) return true;
        Optional<Money> total = quote(purchase, quantity, ask).total();
        return total.isPresent() && ask.of(quantity).add(total.get().amount()).compareTo(budget.amount()) <= 0;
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

    private FeeQuote quote(FeeRequest purchase, BigDecimal quantity, Price ask) {
        return fees.quote(new FeeRequest(purchase.broker(), purchase.depotModel(), purchase.venue(), purchase.issuer(), purchase.productGroup(),
                purchase.side(), purchase.orderType(), quantity, new Money(ask.of(quantity), ask.currency()), purchase.at(), purchase.execution()));
    }

    private static BigDecimal floor(BigDecimal quantity, BigDecimal step) {
        return quantity.divide(step, 0, RoundingMode.FLOOR).multiply(step);
    }
}
