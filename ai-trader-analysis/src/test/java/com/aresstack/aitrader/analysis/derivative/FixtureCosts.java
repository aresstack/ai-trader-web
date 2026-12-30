package com.aresstack.aitrader.analysis.derivative;

import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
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
import java.util.Collections;
import java.util.List;

/**
 * A minimal fee lookup for the derivative tests: the first rule of a tariff that matches venue,
 * issuer, product group, side and volume. Everything else of the cost planning is
 * out of scope here.
 */
public final class FixtureCosts implements CostPlanning {
    private final FeeTariff tariff;

    public FixtureCosts(FeeTariff tariff) {
        this.tariff = tariff;
    }

    @Override public FeeTariff tariff() {
        return tariff;
    }

    @Override public FeeQuote fee(FeeRequest request) {
        for (FeeRule rule : tariff.rules()) {
            if (!matches(rule.broker(), request.broker()) || !matches(rule.venue(), request.venue()) || !matches(rule.issuer(), request.issuer())
                    || !matches(rule.productGroup(), request.productGroup())) continue;
            if (rule.side() != null && rule.side() != request.side()) continue;
            if (!rule.volumeMatches(request.volume().amount())) continue;
            return FeeQuote.estimated(new Money(rule.feeSchedule().feeFor(request.volume().amount()), rule.currency()), tariff.version(), rule.id());
        }
        return FeeQuote.unknown(tariff.version(), "Keine Regel.");
    }

    /** Several names are separated by a bar, in a rule and in a request: one in common is enough. */
    private static boolean matches(String rule, String value) {
        return rule.isEmpty() || !Collections.disjoint(List.of(rule.split("\\|")), List.of(value.split("\\|")));
    }

    @Override public SalePlan planExit(SalePlanRequest request) { throw new UnsupportedOperationException(); }
    @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) { throw new UnsupportedOperationException(); }
    @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                           BigDecimal quantityStep, SalePlanRequest exits) { throw new UnsupportedOperationException(); }
    @Override public Holdings holdings(AccountState account, String instrumentId) { throw new UnsupportedOperationException(); }
    @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) { throw new UnsupportedOperationException(); }
    @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) { return List.of(); }
}
