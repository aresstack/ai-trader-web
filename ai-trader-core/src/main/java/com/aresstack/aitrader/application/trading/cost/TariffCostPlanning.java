package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Cost planning on a tariff. Every call reads the tariff once, so one result never mixes two
 * versions, and a changed tariff file applies from the next call. Pure arithmetic: no broker is
 * contacted and no order is created.
 */
public final class TariffCostPlanning implements CostPlanning {
    private final Supplier<FeeTariff> tariff;
    private final AccountChecks account;

    public TariffCostPlanning(Supplier<FeeTariff> tariff) {
        this(tariff, OrderPrices::of);
    }

    /** @param orderPrice price that values a working buy order; empty when the broker data states none */
    public TariffCostPlanning(Supplier<FeeTariff> tariff, Function<BrokerOrderState, Optional<BigDecimal>> orderPrice) {
        this.tariff = Objects.requireNonNull(tariff, "tariff");
        this.account = new AccountChecks(Objects.requireNonNull(orderPrice, "orderPrice"));
    }

    /** A planning on one fixed tariff, e.g. in a test or a replay that pins the tariff version. */
    public static TariffCostPlanning on(FeeTariff tariff) {
        return new TariffCostPlanning(() -> tariff);
    }

    private TariffFees fees() {
        FeeTariff current = tariff.get();
        return new TariffFees(current == null ? FeeTariff.none() : current);
    }

    @Override public FeeTariff tariff() {
        return fees().tariff();
    }

    @Override public FeeQuote fee(FeeRequest request) {
        return fees().quote(request);
    }

    @Override public SalePlan planExit(SalePlanRequest request) {
        return new ExitPlanner(fees()).plan(request);
    }

    @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) {
        return new ExitPlanner(fees()).breakEven(request, quantity, openCost);
    }

    @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                           BigDecimal quantityStep, SalePlanRequest exits) {
        TariffFees fees = fees();
        return new EntrySizer(fees, new ExitPlanner(fees)).size(purchase, ask, budget, minimumQuantity, quantityStep, exits);
    }

    @Override public Holdings holdings(AccountState state, String instrumentId) {
        return account.holdings(state, instrumentId);
    }

    @Override public Exposure check(PlannedOrder draft, AccountState state, List<UnderlyingLink> links, RiskLimits limits) {
        return account.check(draft, state, links, limits);
    }

    @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) {
        return ExitPlanner.checkLimit(limit, grid);
    }
}
