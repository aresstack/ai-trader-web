package com.aresstack.aitrader.application.trading.cost;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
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

/**
 * Fees, exit planning, holdings and limits: deterministic arithmetic with exact decimals, usable
 * from the desktop, a test and an assistant alike. Nothing here contacts a broker or sends an order.
 */
public interface CostPlanning {
    /** The tariff in force; an unverified or empty tariff makes every fee unknown. */
    FeeTariff tariff();

    /** Fee of one order or execution; unknown when no rule or several contradicting rules apply. */
    FeeQuote fee(FeeRequest request);

    /** Price the requested sales and the remainder; state conflicts in euros and add nothing unasked. */
    SalePlan planExit(SalePlanRequest request);

    /** Smallest valid price at which {@code quantity} remaining pieces cover {@code openCost} and the sale fee. */
    BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost);

    /** Largest quantity a budget buys at the ask after purchase costs; {@code exits} is priced for it when given. */
    EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                          BigDecimal quantityStep, SalePlanRequest exits);

    /** Total, reserved and free pieces of one instrument from one account reading; nothing free unless reconciled. */
    Holdings holdings(AccountState account, String instrumentId);

    /**
     * Check a draft: a buy against the limits per underlying, a sale against the free pieces. A
     * risk-reducing sale is never blocked by cost, volume or buy limits, only by overselling.
     *
     * @param links underlying of every product held or ordered in the account and of the draft
     */
    Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits);

    /** Findings for a limit against a price grid; a user's limit is reported, never changed. */
    List<Finding> checkLimit(BigDecimal limit, PriceGrid grid);

    /** A planning that knows no tariff: fees unknown, arithmetic unavailable. */
    static CostPlanning unavailable(String reason) {
        return new CostPlanning() {
            @Override public FeeTariff tariff() { return FeeTariff.none(); }
            @Override public FeeQuote fee(FeeRequest request) { return FeeQuote.unknown("", reason); }
            @Override public SalePlan planExit(SalePlanRequest request) { throw new UnsupportedOperationException(reason); }
            @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) { throw new UnsupportedOperationException(reason); }
            @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget,
                                                   BigDecimal minimumQuantity, BigDecimal quantityStep, SalePlanRequest exits) {
                throw new UnsupportedOperationException(reason);
            }
            @Override public Holdings holdings(AccountState account, String instrumentId) {
                AccountId id = account == null ? null : account.account();
                return Holdings.unavailable(id, instrumentId, reason);
            }
            @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) {
                throw new UnsupportedOperationException(reason);
            }
            @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) {
                return List.of(Finding.warning(Finding.Codes.NOT_AVAILABLE, reason));
            }
        };
    }
}
