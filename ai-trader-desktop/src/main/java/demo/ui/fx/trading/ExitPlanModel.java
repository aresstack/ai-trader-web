package demo.ui.fx.trading;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Turns what the user entered into a request for the cost planning and collects the answer for
 * display. No arithmetic of its own beyond adding up what the planning returned: fees, thresholds
 * and results come from {@link CostPlanning} alone, so the preview, the order ticket and a test
 * show the same numbers. Free of JavaFX.
 */
public final class ExitPlanModel {
    /** Where the sales go and what the tariff needs to know about the product. */
    public record Product(Listing listing, String issuer, String productGroup, PriceGrid grid) {
        public Product {
            issuer = issuer == null ? "" : issuer;
            productGroup = productGroup == null ? "" : productGroup;
            grid = grid == null ? PriceGrid.unknown() : grid;
        }
    }

    /**
     * @param plan      the priced exit; empty when nothing could be priced
     * @param breakEven break-even of the pieces left after all stated sales; empty when none are left or it is unknown
     * @param remainder pieces left after all stated sales
     * @param openCost  what the remainder still has to earn back: cost basis minus the net proceeds of the stated sales
     * @param problems  why there is no plan, or what limits the break-even
     */
    public record Result(Optional<SalePlan> plan, Optional<BreakEven> breakEven, BigDecimal remainder, Optional<Money> openCost,
                         List<Finding> problems) {
        public static Result none(String code, String message) {
            return new Result(Optional.empty(), Optional.empty(), null, Optional.empty(), List.of(Finding.warning(code, message)));
        }
    }

    public static final String CODE_INPUT = "EXIT_INPUT";

    private final CostPlanning costs;

    public ExitPlanModel(CostPlanning costs) {
        this.costs = costs;
    }

    /** The request the cost planning receives; empty when the input states no position. */
    public Optional<SalePlanRequest> request(Product product, ExitPlanInput input, Sourced<BigDecimal> quoteBid, Instant at) {
        if (product == null || product.listing() == null || !input.hasPosition()) return Optional.empty();
        BigDecimal cost = input.quantity().multiply(input.entryPrice());
        if (input.purchaseCosts() != null) cost = cost.add(input.purchaseCosts());
        List<FifoLots.Lot> lots = List.of(new FifoLots.Lot(input.manualPosition() ? "manuell" : "depot", null, input.quantity(), cost));
        Sourced<BigDecimal> bid = input.manualBid() != null
                ? Sourced.of(input.manualBid(), at, "Eingabe", DataQuality.MANUAL) : quoteBid;
        String currency = product.listing().currency().isBlank() ? "EUR" : product.listing().currency();
        return Optional.of(new SalePlanRequest(product.listing(), product.issuer(), product.productGroup(), lots,
                legs(input.executed()), legs(input.planned()), input.stressPrice(), bid, input.personalThreshold(),
                input.personalOperator(), input.safetyBuffer(),
                input.netTarget() == null ? null : new Money(input.netTarget(), currency), DirectTrading.names(product.listing(), product.issuer()),
                product.grid(), at));
    }

    private static List<SalePlanRequest.Leg> legs(List<ExitPlanInput.Sale> sales) {
        List<SalePlanRequest.Leg> legs = new ArrayList<>();
        for (ExitPlanInput.Sale sale : sales) {
            if (sale.complete()) legs.add(new SalePlanRequest.Leg(sale.quantity(), sale.price(), sale.intent()));
        }
        return legs;
    }

    public Result preview(Product product, ExitPlanInput input, Sourced<BigDecimal> quoteBid, Instant at) {
        if (!input.hasPosition()) {
            return Result.none(CODE_INPUT, "Stückzahl und Einstand der Position angeben, dann wird der Ausstieg durchgerechnet.");
        }
        BigDecimal sold = BigDecimal.ZERO;
        for (ExitPlanInput.Sale sale : input.executed()) if (sale.complete()) sold = sold.add(sale.quantity());
        for (ExitPlanInput.Sale sale : input.planned()) if (sale.complete()) sold = sold.add(sale.quantity());
        if (sold.compareTo(input.quantity()) > 0) {
            // Selling more than the position holds is the one thing a preview must never price.
            return new Result(Optional.empty(), Optional.empty(), null, Optional.empty(), List.of(Finding.blocking(
                    Finding.Codes.OVERSELL, "Die Verkäufe umfassen " + TradingText.quantity(sold) + " Stück, die Position nur "
                            + TradingText.quantity(input.quantity()) + ". Es fehlen " + TradingText.quantity(sold.subtract(input.quantity()))
                            + " Stück.")));
        }
        Optional<SalePlanRequest> request = request(product, input, quoteBid, at);
        if (request.isEmpty()) return Result.none(CODE_INPUT, "Kein Handelsplatz für das Produkt bekannt.");
        SalePlan plan;
        try {
            plan = costs.planExit(request.get());
        } catch (UnsupportedOperationException unavailable) {
            return Result.none(Finding.Codes.NOT_AVAILABLE, unavailable.getMessage());
        }
        BigDecimal remainder = plan.remainingQuantity();
        List<Finding> problems = new ArrayList<>();
        Optional<Money> openCost = openCost(request.get(), plan, problems);
        Optional<BreakEven> breakEven = Optional.empty();
        if (remainder != null && remainder.signum() > 0 && openCost.isPresent()) {
            try {
                breakEven = Optional.of(costs.breakEven(request.get(), remainder, openCost.get()));
            } catch (UnsupportedOperationException unavailable) {
                problems.add(Finding.warning(Finding.Codes.NOT_AVAILABLE, unavailable.getMessage()));
            }
        }
        return new Result(Optional.of(plan), breakEven, remainder, openCost, problems);
    }

    /**
     * Cost basis of the whole position minus what the stated sales bring in after their fees. With
     * an unknown fee no net figure exists, so the remainder's break-even stays open as well.
     */
    private static Optional<Money> openCost(SalePlanRequest request, SalePlan plan, List<Finding> problems) {
        BigDecimal basis = request.lots().stream().map(FifoLots.Lot::cost).reduce(BigDecimal.ZERO, BigDecimal::add);
        String currency = plan.totalGross().currency();
        Money open = new Money(basis, currency);
        for (SaleLeg leg : plan.legs()) {
            if (leg.state() == SaleLeg.State.STRESS) continue;
            Optional<Money> fee = leg.fee().total();
            if (fee.isEmpty()) {
                problems.add(Finding.warning(Finding.Codes.FEE_UNKNOWN,
                        "Die Gewinnschwelle des Rests bleibt offen, solange eine Verkaufsgebühr unbekannt ist."));
                return Optional.empty();
            }
            open = open.minus(leg.grossVolume()).plus(fee.get());
        }
        return Optional.of(open);
    }
}
