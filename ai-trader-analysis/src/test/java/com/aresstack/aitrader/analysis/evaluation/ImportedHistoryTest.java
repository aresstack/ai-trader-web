package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.history.TradeExportReader;
import com.aresstack.aitrader.application.trading.history.TradeHistory;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Import, FIFO and grouping of the real history, including acceptance case B09. */
class ImportedHistoryTest {
    /** A reader that turns file content into rows through a table, with the checksum the real readers would give. */
    static TradeExportReader reader(Map<String, Function<ImportSource, List<ImportedTrade>>> files) {
        return new TradeExportReader() {
            @Override public ImportSource.Kind kind() { return ImportSource.Kind.TURNOVER_OVERVIEW; }
            @Override public boolean recognises(byte[] content) { return files.containsKey(new String(content, StandardCharsets.UTF_8)); }
            @Override public ImportPreview read(String fileName, byte[] content) {
                String text = new String(content, StandardCharsets.UTF_8);
                ImportSource source = HistoryFixtures.source(kind(), PositionGrouping.sha(text));
                return new ImportPreview(source, List.of(), files.get(text).apply(source), 0, 0, List.of());
            }
        };
    }

    private static List<ImportedTrade> reference(ImportSource source) {
        return List.of(HistoryFixtures.trade(source, 5, TradingFixtures.PRODUCT, OrderDraft.Side.SELL, "120", "4", HistoryFixtures.SALE),
                HistoryFixtures.trade(source, 6, TradingFixtures.PRODUCT, OrderDraft.Side.BUY, "50", "3", HistoryFixtures.SECOND_BUY),
                HistoryFixtures.trade(source, 7, TradingFixtures.PRODUCT, OrderDraft.Side.BUY, "100", "2", HistoryFixtures.FIRST_BUY));
    }

    private static List<ImportedTrade> referenceAndRest(ImportSource source) {
        List<ImportedTrade> rows = new ArrayList<>();
        rows.add(HistoryFixtures.trade(source, 5, TradingFixtures.PRODUCT, OrderDraft.Side.SELL, "30", "5", HistoryFixtures.SALE.plusDays(7)));
        for (ImportedTrade trade : reference(source)) {
            rows.add(HistoryFixtures.trade(source, trade.sourceLine() + 1, TradingFixtures.PRODUCT, trade.side(),
                    trade.quantity().toPlainString(), trade.price().toPlainString(), trade.tradeDate()));
        }
        return rows;
    }

    private static TradeHistory history(TradeHistoryStore store) {
        return new ImportedHistory(List.of(reader(Map.of("first", ImportedHistoryTest::reference, "second", ImportedHistoryTest::referenceAndRest))), store, CurrencyRates.none());
    }

    private static byte[] file(String name) {
        return name.getBytes(StandardCharsets.UTF_8);
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test void b09FifoCostResultAndRemainder() {
        TradeHistory history = history(TradeHistoryStore.inMemory());

        java.util.concurrent.atomic.AtomicInteger told = new java.util.concurrent.atomic.AtomicInteger();
        history.onChange(told::incrementAndGet);
        assertEquals(3, history.commit(history.preview("umsaetze.csv", file("first"))));
        assertEquals(1, told.get(), "every window learns of the import");

        assertEquals(1, history.groups().size());
        PositionGroup group = history.groups().get(0);
        assertEquals(List.of(PositionGroup.Role.OPENING, PositionGroup.Role.BUY_ABOVE_COST, PositionGroup.Role.PARTIAL_SALE),
                group.legs().stream().map(PositionGroup.Leg::role).toList());
        assertAmount("260", group.matches().stream().map(FifoLots.Match::cost).reduce(BigDecimal.ZERO, BigDecimal::add));
        assertEquals(2, group.matches().size());
        assertAmount("100", group.matches().get(0).quantity());
        assertAmount("20", group.matches().get(1).quantity());
        assertTrue(Money.eur("220").sameValue(group.realised()));
        assertFalse(group.closed());
        assertAmount("30", group.openQuantity());
        assertEquals(1, group.openLots().size());
        assertAmount("30", group.openLots().get(0).quantity());
        assertAmount("3", group.openLots().get(0).unitCost());
        assertTrue(group.variants().isEmpty());
    }

    @Test void b09ImportingTheSameFileAgainChangesNothing() {
        TradeHistory history = history(TradeHistoryStore.inMemory());
        history.commit(history.preview("umsaetze.csv", file("first")));
        List<PositionGroup> before = history.groups();

        ImportPreview again = history.preview("umsaetze-kopie.csv", file("first"));

        assertEquals(3, again.alreadyImported());
        assertTrue(Finding.contains(again.problems(), ImportedHistory.ALREADY_IMPORTED));
        assertEquals(0, history.commit(again));
        assertEquals(3, history.trades().size());
        assertEquals(before, history.groups());
    }

    @Test void aLaterFileWithAnOverlappingPeriodAddsOnlyWhatIsNew() {
        TradeHistory history = history(TradeHistoryStore.inMemory());
        history.commit(history.preview("januar-februar.csv", file("first")));

        ImportPreview later = history.preview("februar-maerz.csv", file("second"));

        assertEquals(3, later.alreadyImported());
        assertEquals(1, history.commit(later));
        assertEquals(4, history.trades().size());
        PositionGroup group = history.groups().get(0);
        assertTrue(group.closed());
        assertTrue(Money.eur("280").sameValue(group.realised()));
        assertEquals(PositionGroup.Role.CLOSING, group.legs().get(3).role());
    }

    @Test void theReportCountsClosedPositionsOnlyAndIsMarkedReal() {
        TradeHistory history = history(TradeHistoryStore.inMemory());
        history.commit(history.preview("a.csv", file("first")));
        PerformanceReport open = history.report();
        assertEquals(PerformanceReport.Origin.REAL, open.origin());
        assertEquals(Optional.empty(), open.run());
        assertEquals(0, open.wins());
        assertTrue(Finding.contains(open.findings(), PerformanceMetrics.NOT_COUNTED));

        history.commit(history.preview("b.csv", file("second")));
        PerformanceReport closed = history.report();
        assertEquals(1, closed.wins());
        assertEquals(1, closed.decided());
        assertTrue(Money.eur("280").sameValue(closed.netProfit()));
        assertTrue(Money.eur("350").sameValue(closed.capitalBound().orElseThrow()));
        assertEquals(Optional.empty(), closed.costShare());
        assertTrue(Finding.contains(closed.findings(), Finding.Codes.SMALL_SAMPLE));
    }

    @Test void aGroupCanBeTiedToAPlanAndKeepsItAcrossReads() {
        TradeHistoryStore store = TradeHistoryStore.inMemory();
        TradeHistory history = history(store);
        history.commit(history.preview("a.csv", file("first")));
        String id = history.groups().get(0).id();

        history.assign(id, new PlanId("PLAN-1"));

        assertEquals(Optional.of(new PlanId("PLAN-1")), history(store).group(id).orElseThrow().planId());
        assertThrows(IllegalArgumentException.class, () -> history.assign("G-unknown", new PlanId("PLAN-1")));
    }

    @Test void aFileWithABlockingFindingIsNotCommitted() {
        TradeHistory history = history(TradeHistoryStore.inMemory());
        ImportPreview blocked = new ImportPreview(HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "x"), List.of(),
                HistoryFixtures.referenceTrades(), 0, 0, List.of(Finding.blocking("IMPORT_COLUMN_MISSING", "Spalte fehlt.")));
        assertThrows(IllegalArgumentException.class, () -> history.commit(blocked));
        assertTrue(history.trades().isEmpty());
    }
}
