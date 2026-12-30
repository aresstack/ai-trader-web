package com.aresstack.aitrader.domain.trading;

import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.trading.cost.BrokerOrderState;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Pin the behaviour every package relies on in the shared value types. */
class SharedContractTest {
    private static BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    @Test void fifoSplitsCostAcrossLotsAndKeepsTheRemainder() {
        FifoLots lots = new FifoLots();
        lots.buy("b1", null, n("100"), n("200"));
        lots.buy("b2", null, n("50"), n("150"));
        FifoLots.Sale sale = lots.sell("s1", n("120"));
        assertEquals(0, n("260").compareTo(sale.costBasis()));
        assertEquals(2, sale.matches().size());
        assertEquals(0, n("220").compareTo(n("120").multiply(n("4")).subtract(sale.costBasis())));
        assertEquals(0, n("30").compareTo(lots.openQuantity()));
        assertEquals(0, n("90").compareTo(lots.openCost()));
        assertEquals(0, n("3").compareTo(lots.openLots().get(0).unitCost()));
    }

    @Test void fifoRefusesToOversellAndChangesNothing() {
        FifoLots lots = new FifoLots();
        lots.buy("b1", null, n("10"), n("10"));
        FifoLots.InsufficientLotsException failure = assertThrows(FifoLots.InsufficientLotsException.class, () -> lots.sell("s1", n("11")));
        assertEquals(0, BigDecimal.ONE.compareTo(failure.missing()));
        assertEquals(0, n("10").compareTo(lots.openQuantity()));
    }

    @Test void thresholdOperatorsDifferExactlyAtTheThreshold() {
        assertTrue(VolumeOperator.GTE.satisfied(n("1000.00"), n("1000")));
        assertFalse(VolumeOperator.GT.satisfied(n("1000.00"), n("1000")));
        assertEquals(0, n("500").compareTo(VolumeOperator.GTE.minimumQuantity(n("1000"), n("2.00"))));
        assertEquals(0, n("501").compareTo(VolumeOperator.GT.minimumQuantity(n("1000"), n("2.00"))));
        assertEquals(0, n("521").compareTo(VolumeOperator.GTE.minimumQuantity(n("1000"), n("1.92"))));
        assertEquals(0, n("521").compareTo(VolumeOperator.GT.minimumQuantity(n("1000"), n("1.92"))));
    }

    @Test void priceGridSwitchesTickAtTheRangeBoundary() {
        PriceGrid grid = new PriceGrid(List.of(new PriceGrid.Step(BigDecimal.ZERO, n("0.001")), new PriceGrid.Step(BigDecimal.ONE, n("0.01"))));
        assertEquals(Optional.of(true), grid.valid(n("0.964")));
        assertEquals(Optional.of(false), grid.valid(n("1.005")));
        assertEquals(0, n("0.964").compareTo(grid.atLeast(n("0.9631")).orElseThrow()));
        assertEquals(0, n("1.00").compareTo(grid.above(n("0.999")).orElseThrow()));
        assertEquals(0, n("1.01").compareTo(grid.above(n("1.00")).orElseThrow()));
        assertEquals(0, n("1.02").compareTo(grid.atLeast(n("1.011")).orElseThrow()));
        assertEquals(0, n("1.01").compareTo(grid.atMost(n("1.019")).orElseThrow()));
        assertEquals(Optional.empty(), PriceGrid.unknown().valid(n("1.00")));
        assertEquals(Optional.empty(), PriceGrid.unknown().atLeast(n("1.00")));
    }

    @Test void feeRuleCountsBothBoundaryDays() {
        FeeRule rule = new FeeRule("r1", "demo", "", "", "", "", OrderDraft.Side.SELL, null, LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 31), "EUR", n("1000"), VolumeOperator.GTE, null, FeeSchedule.free(), null, null, "", null);
        assertTrue(rule.validOn(LocalDate.of(2026, 1, 1)));
        assertTrue(rule.validOn(LocalDate.of(2026, 1, 31)));
        assertFalse(rule.validOn(LocalDate.of(2026, 2, 1)));
        assertTrue(rule.volumeMatches(n("1000")));
        assertFalse(rule.volumeMatches(n("999.99")));
    }

    @Test void unknownFeeNeverCarriesAnAmount() {
        FeeQuote unknown = FeeQuote.unknown("v1", "Tarif nicht geprüft.");
        assertTrue(unknown.total().isEmpty());
        assertFalse(unknown.complete());
        assertThrows(IllegalArgumentException.class, () -> new FeeQuote(com.aresstack.aitrader.domain.trading.cost.FeeStatus.UNKNOWN,
                Optional.of(Money.eur("0")), null, "", "", null));
    }

    @Test void onlyReconciledHoldingsStateFreePieces() {
        AccountId account = new AccountId("A");
        assertEquals(0, n("1000").compareTo(new Holdings(account, "I", Holdings.Status.RECONCILED, n("1600"), n("600"), null, "").free().orElseThrow()));
        assertTrue(new Holdings(account, "I", Holdings.Status.STALE, n("1600"), n("600"), null, "").free().isEmpty());
        assertTrue(Holdings.unavailable(account, "I", "getrennt").free().isEmpty());
        assertFalse(Holdings.unavailable(account, "I", "getrennt").confirmedFlat());
    }

    @Test void aCancelRequestAloneReleasesNothing() {
        BrokerOrderState working = new BrokerOrderState("1", "I", OrderDraft.Side.SELL, n("1000"), n("500"), OrderLifecycleStatus.ACTIVE, true);
        assertEquals(0, n("500").compareTo(working.reserved()));
        BrokerOrderState cancelled = new BrokerOrderState("1", "I", OrderDraft.Side.SELL, n("1000"), n("500"), OrderLifecycleStatus.CANCELED, false);
        assertEquals(0, BigDecimal.ZERO.compareTo(cancelled.reserved()));
    }

    @Test void riskExitsOutrankProfitTaking() {
        assertTrue(OrderIntent.PRODUCT_TERMINATION.priority() < OrderIntent.RISK_EXIT.priority());
        assertTrue(OrderIntent.RISK_EXIT.priority() < OrderIntent.THESIS_EXIT.priority());
        assertTrue(OrderIntent.THESIS_EXIT.priority() < OrderIntent.PROFIT_TARGET.priority());
        assertTrue(OrderIntent.RISK_EXIT.riskReducing());
        assertFalse(OrderIntent.PARTIAL_PROFIT.riskReducing());
    }

    @Test void moneyRefusesToMixCurrencies() {
        assertThrows(IllegalArgumentException.class, () -> Money.eur("1").plus(Money.of("1", "USD")));
        assertTrue(Money.eur("1.0").sameValue(Money.eur("1.00")));
    }

    @Test void theUnavailableDeskAnswersWithoutThrowingOnReads() {
        try (TradingDesk desk = TradingDesk.unavailable()) {
            assertTrue(desk.plans().plans().isEmpty());
            assertTrue(desk.strategies().catalog().isEmpty());
            assertTrue(desk.costs().tariff().isEmpty());
            assertTrue(desk.evaluation().runs().isEmpty());
            assertFalse(desk.data().account().reconciled());
        }
    }

    @Test void openBuyOrderBindsItsOpenPiecesTimesItsLimit() {
        BrokerOrderState buy = new BrokerOrderState("B1", "X", OrderDraft.Side.BUY, new BigDecimal("200"),
                new BigDecimal("50"), OrderLifecycleStatus.ACTIVE, false, new BigDecimal("2.00"));
        assertEquals(0, new BigDecimal("300").compareTo(buy.reservedValue().orElseThrow()));
        assertEquals(0, BigDecimal.ZERO.compareTo(buy.reserved()));
        BrokerOrderState unpriced = new BrokerOrderState("B2", "X", OrderDraft.Side.BUY, new BigDecimal("200"),
                null, OrderLifecycleStatus.ACTIVE, false);
        assertTrue(unpriced.reservedValue().isEmpty());
        BrokerOrderState filled = new BrokerOrderState("B3", "X", OrderDraft.Side.BUY, new BigDecimal("200"),
                new BigDecimal("200"), OrderLifecycleStatus.FILLED, false, new BigDecimal("2.00"));
        assertEquals(0, BigDecimal.ZERO.compareTo(filled.reservedValue().orElseThrow()));
        BrokerOrderState unclear = new BrokerOrderState("B4", "X", OrderDraft.Side.BUY, new BigDecimal("200"),
                null, OrderLifecycleStatus.UNKNOWN, false, new BigDecimal("2.00"));
        assertTrue(unclear.reservedValue().isEmpty());
    }

    @Test void everyFeeRequestNamesTheSameTariffGroup() {
        assertEquals("WARRANT", com.aresstack.aitrader.domain.trading.derivative.ProductType.DISCOUNT_CALL.tariffGroup());
        assertEquals("KNOCK_OUT", com.aresstack.aitrader.domain.trading.derivative.ProductType.TURBO_LONG.tariffGroup());
        assertEquals("CERTIFICATE", com.aresstack.aitrader.domain.trading.derivative.ProductType.FACTOR_LONG.tariffGroup());
        assertEquals("", com.aresstack.aitrader.domain.trading.derivative.ProductType.UNKNOWN.tariffGroup());
        assertEquals("WARRANT", com.aresstack.aitrader.domain.trading.derivative.ProductType.tariffGroupOf("Optionsschein"));
        assertEquals("", com.aresstack.aitrader.domain.trading.derivative.ProductType.tariffGroupOf(null));
    }
}
