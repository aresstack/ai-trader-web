package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.NOW;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.TRADEGATE;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.WORLD_ACC;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.XETRA;
import static com.aresstack.aitrader.analysis.research.etf.EtfTestSupport.product;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The screener's fee requests against the real tariff engine of the cost package, with a synthetic
 * tariff whose rules name the product group "ETF". None of the rates is a real condition.
 */
class EtfTariffRulesTest {
    private static FeeRule rule(String id, String venue, String group, OrderDraft.Side side, String minVolume, FeeSchedule fee, String thirdParty) {
        return new FeeRule(id, "comdirect", "", venue, "", group, side, null, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), "EUR",
                minVolume == null ? null : new BigDecimal(minVolume), minVolume == null ? null : VolumeOperator.GTE, FeeRule.Basis.ORDER_VOLUME,
                fee, new BigDecimal(thirdParty), FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Testtarif", NOW);
    }

    /** 4.90 + 0.25 %, at least 9.90 and at most 59.90, plus 2.50 venue costs; purchases from 1,000 EUR at Tradegate cost nothing. */
    private static FeeTariff tariff(boolean verified) {
        FeeSchedule regular = new FeeSchedule(new BigDecimal("4.90"), new BigDecimal("0.25"), new BigDecimal("9.90"), new BigDecimal("59.90"));
        return new FeeTariff("test-etf", ZoneId.of("Europe/Berlin"), List.of(
                rule("etf-regular", "", "ETF", null, null, regular, "2.50"),
                rule("etf-purchase-from-threshold", "Tradegate", "ETF", OrderDraft.Side.BUY, "1000", FeeSchedule.free(), "0"),
                rule("warrant-flat", "", "WARRANT", null, null, FeeSchedule.fixed("3.90"), "0")), "Testtarif", verified);
    }

    private static EtfCostComparison compare(FeeTariff tariff, com.aresstack.aitrader.domain.Listing listing, String budget) {
        EtfTradeCosts costs = new EtfTradeCosts(TariffCostPlanning.on(tariff), List::of);
        return costs.compare(new EtfTradeCosts.Request(product(WORLD_ACC, "Demo Core MSCI World UCITS ETF USD (Acc)"), listing,
                new BigDecimal("100.00"), new BigDecimal("99.90"), Money.eur(budget), List.of(new BigDecimal("10")), PriceGrid.uniform("0.01"),
                "comdirect", "", NOW, null, null, null));
    }

    @Test void etfRulesOfTheTariffPriceBothSidesAndTheVenueRuleMatchesByName() {
        EtfCostComparison tradegate = compare(tariff(true), TRADEGATE, "2000");

        assertEquals(0, new BigDecimal("20").compareTo(tradegate.quantity()), "the free purchase leaves room for 20 pieces");
        assertTrue(Money.eur("0.00").sameValue(tradegate.purchaseFee().total().orElseThrow()));
        assertEquals("etf-purchase-from-threshold", tradegate.purchaseFee().ruleId());
        // Sale of 1,998.00: 4.90 + 0.25 % = 9.895, lifted to the minimum 9.90, plus 2.50 venue costs.
        assertTrue(Money.eur("12.40").sameValue(tradegate.saleFeeNow().total().orElseThrow()));
        assertEquals("etf-regular", tradegate.saleFeeNow().ruleId(), "the purchase rule does not carry over to the sale");
        assertTrue(Money.eur("-14.40").sameValue(tradegate.immediateExit().orElseThrow()));
        assertTrue(tradegate.breakEven().bid().isPresent());
    }

    @Test void anotherVenueAndASmallerOrderPayTheRegularEtfFee() {
        EtfCostComparison xetra = compare(tariff(true), XETRA, "2000");
        assertEquals("etf-regular", xetra.purchaseFee().ruleId());
        assertEquals(0, new BigDecimal("19").compareTo(xetra.quantity()));
        // Purchase of 1,900.00: 4.90 + 4.75 = 9.65, lifted to 9.90, plus 2.50.
        assertTrue(Money.eur("12.40").sameValue(xetra.purchaseFee().total().orElseThrow()));

        EtfCostComparison small = compare(tariff(true), TRADEGATE, "999.99");
        assertEquals("etf-regular", small.purchaseFee().ruleId(), "below the threshold the venue rule does not apply");
    }

    @Test void anUnconfirmedTariffLeavesEveryEtfFeeOpen() {
        EtfCostComparison open = compare(tariff(false), TRADEGATE, "2000");
        assertFalse(open.purchaseFee().complete());
        assertTrue(open.immediateExit().isEmpty(), "nothing is computed from an unknown fee");
        assertTrue(open.breakEven() == null || open.breakEven().bid().isEmpty());
    }
}
