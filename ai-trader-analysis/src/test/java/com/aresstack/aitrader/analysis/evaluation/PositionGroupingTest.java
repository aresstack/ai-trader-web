package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PositionGroupingTest {
    private static final ImportSource FILE = HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "file-a");
    private static final ImportSource TAX = HistoryFixtures.source(ImportSource.Kind.TAX_DETAIL, "file-tax");
    private static final LocalDate DAY = LocalDate.of(2026, 2, 2);
    private static final InstrumentRef PRODUCT = TradingFixtures.PRODUCT;
    private int line = 10;

    private ImportedTrade buy(String quantity, String price, int day) {
        return HistoryFixtures.trade(FILE, line++, PRODUCT, OrderDraft.Side.BUY, quantity, price, DAY.plusDays(day));
    }

    private ImportedTrade sell(String quantity, String price, int day) {
        return HistoryFixtures.trade(FILE, line++, PRODUCT, OrderDraft.Side.SELL, quantity, price, DAY.plusDays(day));
    }

    private static List<PositionGroup.Role> roles(PositionGroup group) {
        return group.legs().stream().map(PositionGroup.Leg::role).toList();
    }

    @Test void aBuyAfterThePositionWasFlatIsAReentryInItsOwnGroup() {
        List<PositionGroup> groups = PositionGrouping.groups(List.of(buy("10", "1", 0), sell("10", "2", 1), buy("5", "1", 2)), Map.of());
        assertEquals(2, groups.size());
        assertEquals(List.of(PositionGroup.Role.OPENING, PositionGroup.Role.CLOSING), roles(groups.get(0)));
        assertTrue(groups.get(0).closed());
        assertTrue(Money.eur("10").sameValue(groups.get(0).realised()));
        assertEquals(List.of(PositionGroup.Role.REENTRY_AFTER_CLOSE), roles(groups.get(1)));
        assertFalse(groups.get(1).closed());
    }

    @Test void buysBelowAndAboveTheAverageCostAreToldApart() {
        PositionGroup group = PositionGrouping.groups(List.of(buy("10", "2", 0), buy("10", "1", 1), buy("10", "3", 2)), Map.of()).get(0);
        assertEquals(List.of(PositionGroup.Role.OPENING, PositionGroup.Role.BUY_BELOW_COST, PositionGroup.Role.BUY_ABOVE_COST), roles(group));
    }

    @Test void twoFillsOfOneOrderAreNoSecondDecision() {
        ImportedTrade first = HistoryFixtures.trade(FILE, 1, PRODUCT, OrderDraft.Side.BUY, "60", "2", DAY, LocalDateTime.of(2026, 2, 2, 9, 5), "ORD-1", null);
        ImportedTrade second = HistoryFixtures.trade(FILE, 2, PRODUCT, OrderDraft.Side.BUY, "40", "2", DAY, LocalDateTime.of(2026, 2, 2, 9, 7), "ORD-1", null);
        PositionGroup group = PositionGrouping.groups(List.of(first, second), Map.of()).get(0);
        assertEquals(List.of(PositionGroup.Role.OPENING, PositionGroup.Role.PARTIAL_FILL_OF_SAME_ORDER), roles(group));
    }

    @Test void withoutTimeOrOrderReferenceTheIntentStaysUnknown() {
        PositionGroup group = PositionGrouping.groups(List.of(buy("60", "2", 0), buy("40", "2", 0)), Map.of()).get(0);
        assertEquals(List.of(PositionGroup.Role.OPENING, PositionGroup.Role.UNKNOWN), roles(group));
        assertTrue(Finding.contains(group.findings(), PositionGrouping.INTENT_UNKNOWN));
    }

    @Test void buyAndSaleOnOneDayWithoutTimesAreFlaggedAndBothOrdersCalculated() {
        PositionGroup group = PositionGrouping.groups(List.of(buy("10", "1", 0), sell("10", "4", 1), buy("10", "3", 1)), Map.of()).get(0);
        assertTrue(Finding.contains(group.findings(), PositionGrouping.INTRADAY_ORDER_UNCLEAR));
        assertEquals(List.of("Käufe vor Verkäufen", "Verkäufe vor Käufen"), group.variants().stream().map(PositionGroup.Variant::assumption).toList());
        assertTrue(Money.eur("30").sameValue(group.variants().get(0).realised()));
        assertTrue(Money.eur("30").sameValue(group.variants().get(1).realised()));
        // Buys first: the position was added to and stays one idea.
        assertEquals(List.of(PositionGroup.Role.OPENING, PositionGroup.Role.BUY_ABOVE_COST, PositionGroup.Role.PARTIAL_SALE), roles(group));
    }

    @Test void whenTheSaleNeedsTheSameDaysBuyTheOrderIsNotInDoubt() {
        PositionGroup group = PositionGrouping.groups(List.of(buy("10", "1", 0), buy("10", "3", 1), sell("15", "4", 1)), Map.of()).get(0);
        assertFalse(Finding.contains(group.findings(), PositionGrouping.INTRADAY_ORDER_UNCLEAR));
        assertTrue(group.variants().isEmpty());
        assertTrue(Money.eur("35").sameValue(group.realised()));
    }

    @Test void executionTimesDecideTheOrderWithinADay() {
        ImportedTrade open = buy("10", "1", 0);
        ImportedTrade sale = HistoryFixtures.trade(FILE, 30, PRODUCT, OrderDraft.Side.SELL, "10", "4", DAY.plusDays(1), LocalDateTime.of(2026, 2, 3, 9, 30), "", null);
        ImportedTrade again = HistoryFixtures.trade(FILE, 29, PRODUCT, OrderDraft.Side.BUY, "10", "3", DAY.plusDays(1), LocalDateTime.of(2026, 2, 3, 15, 0), "", null);
        List<PositionGroup> groups = PositionGrouping.groups(List.of(open, again, sale), Map.of());
        assertEquals(2, groups.size());
        assertEquals(List.of(PositionGroup.Role.REENTRY_AFTER_CLOSE), roles(groups.get(1)));
        assertTrue(groups.get(0).variants().isEmpty());
    }

    @Test void aSaleWithoutAnImportedPurchaseIsReportedAndNotMatched() {
        PositionGroup group = PositionGrouping.groups(List.of(sell("10", "4", 0)), Map.of()).get(0);
        assertTrue(Finding.contains(group.findings(), PositionGrouping.HISTORY_INCOMPLETE));
        assertEquals(List.of(PositionGroup.Role.UNKNOWN), roles(group));
        assertTrue(group.matches().isEmpty());
        assertEquals(0, group.realised().signum());
    }

    @Test void statedPurchaseAndSaleCostsEnterTheResultOnce() {
        ImportedTrade bought = HistoryFixtures.trade(FILE, 1, PRODUCT, OrderDraft.Side.BUY, "100", "2", DAY, null, "", "3.90");
        ImportedTrade half = HistoryFixtures.trade(FILE, 2, PRODUCT, OrderDraft.Side.SELL, "50", "3", DAY.plusDays(1), null, "", "3.90");
        ImportedTrade rest = HistoryFixtures.trade(FILE, 3, PRODUCT, OrderDraft.Side.SELL, "50", "3", DAY.plusDays(2), null, "", null);
        PositionGroup group = PositionGrouping.groups(List.of(bought, half, rest), Map.of()).get(0);
        // 300 sold, 203.90 paid, 3.90 for the first sale.
        assertTrue(Money.eur("92.20").sameValue(group.realised()));
    }

    @Test void theTaxViewAddsItsResultToTheMatchingSaleWithoutDoublingThePosition() {
        List<ImportedTrade> trades = new ArrayList<>(HistoryFixtures.referenceTrades());
        ImportedTrade sale = trades.get(0);
        trades.add(new ImportedTrade("tax-1", TAX, 4, sale.account(), sale.instrument(), OrderDraft.Side.SELL, sale.quantity(), null, Money.eur("480"),
                sale.tradeDate(), null, sale.tradeDate().plusDays(2), Optional.empty(), Optional.empty(), Optional.of(Money.eur("-55")),
                Optional.of(Money.eur("215")), ""));

        List<PositionGroup> groups = PositionGrouping.groups(trades, Map.of());

        assertEquals(1, groups.size());
        PositionGroup group = groups.get(0);
        assertEquals(3, group.legs().size());
        assertTrue(Money.eur("220").sameValue(group.realised()));
        assertTrue(Money.eur("215").sameValue(group.reportedTaxResult().orElseThrow()));
        Finding differs = group.findings().stream().filter(finding -> finding.code().equals(PositionGrouping.TAX_RESULT_DIFFERS)).findFirst().orElseThrow();
        assertTrue(differs.message().contains("belegt keine Gebühr"));
    }

    @Test void aTaxRowThatFitsTwoSalesIsAssignedToNeither() {
        List<ImportedTrade> trades = new ArrayList<>(List.of(buy("20", "1", 0), sell("10", "2", 1), sell("10", "2", 1)));
        // Two tax rows for three possible sales would be fine; three rows for two sales are not unique.
        for (int i = 0; i < 3; i++) {
            trades.add(new ImportedTrade("tax-" + i, TAX, 4 + i, HistoryFixtures.DEPOT, new InstrumentRef("", PRODUCT.wkn(), "", ""), OrderDraft.Side.SELL,
                    new java.math.BigDecimal("10"), null, Money.eur("20"), DAY.plusDays(1), null, null, Optional.empty(), Optional.empty(), Optional.empty(),
                    Optional.of(Money.eur("10")), ""));
        }
        PositionGroup group = PositionGrouping.groups(trades, Map.of()).get(0);
        assertTrue(Finding.contains(group.findings(), PositionGrouping.TAX_ROW_UNMATCHED));
        assertEquals(Optional.empty(), group.reportedTaxResult());
    }

    @Test void positionsOfTwoAccountsNeverShareLots() {
        ImportedTrade here = buy("10", "1", 0);
        ImportedTrade there = new ImportedTrade("other-1", FILE, 99, "9990002", here.instrument(), OrderDraft.Side.SELL, here.quantity(), here.price(),
                here.turnover(), DAY.plusDays(1), null, null, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), "");
        List<PositionGroup> groups = PositionGrouping.groups(List.of(here, there), Map.of());
        assertEquals(2, groups.size());
        assertTrue(groups.stream().anyMatch(group -> Finding.contains(group.findings(), PositionGrouping.HISTORY_INCOMPLETE)));
    }
}
