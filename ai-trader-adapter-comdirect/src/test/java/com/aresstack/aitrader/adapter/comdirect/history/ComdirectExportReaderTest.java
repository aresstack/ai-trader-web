package com.aresstack.aitrader.adapter.comdirect.history;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.application.trading.history.TradeExportReader;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComdirectExportReaderTest {
    private final List<TradeExportReader> readers = ComdirectExports.readers(TradingFixtures.clock());

    private TradeExportReader readerFor(byte[] content) {
        return readers.stream().filter(reader -> reader.recognises(content)).findFirst().orElseThrow();
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test void readsTheTurnoverOverviewBehindItsPreamble() {
        byte[] content = HistoryFixtures.windows(HistoryFixtures.turnoverOverview());
        TradeExportReader reader = readerFor(content);
        assertEquals(ImportSource.Kind.TURNOVER_OVERVIEW, reader.kind());

        ImportPreview preview = reader.read("umsaetze.csv", content);

        assertTrue(preview.committable());
        assertEquals("windows-1252", preview.source().charset());
        assertEquals(64, preview.source().sha256().length());
        assertEquals(8, preview.columns().size());
        assertEquals(0, preview.skippedLines());
        assertEquals(3, preview.rows().size());
        ImportedTrade sale = preview.rows().get(0);
        assertEquals(OrderDraft.Side.SELL, sale.side());
        assertAmount("120", sale.quantity());
        assertAmount("4", sale.price());
        assertTrue(Money.eur("480").sameValue(sale.turnover()));
        assertEquals(LocalDate.of(2026, 2, 11), sale.tradeDate());
        assertEquals(LocalDate.of(2026, 2, 13), sale.bookingDate());
        assertEquals(Optional.empty(), sale.executionTime());
        assertEquals(Optional.empty(), sale.costs());
        assertEquals("DEMO01", sale.instrument().wkn());
        assertEquals("Demo Discount-Call 1", sale.instrument().name());
        assertEquals(HistoryFixtures.DEPOT, sale.account());
        assertEquals(5, sale.sourceLine());
        assertEquals(OrderDraft.Side.BUY, preview.rows().get(1).side());
        assertAmount("50", preview.rows().get(1).quantity());
        assertEquals(OrderDraft.Side.BUY, preview.rows().get(2).side());
        assertAmount("100", preview.rows().get(2).quantity());
    }

    @Test void theSameContentGivesTheSameIdsAndOtherContentOthers() {
        byte[] content = HistoryFixtures.windows(HistoryFixtures.turnoverOverview());
        TradeExportReader reader = readerFor(content);
        List<String> first = reader.read("a.csv", content).rows().stream().map(ImportedTrade::id).toList();
        List<String> again = reader.read("renamed.csv", content).rows().stream().map(ImportedTrade::id).toList();
        assertEquals(first, again);
        assertEquals(3, first.stream().distinct().count());

        byte[] other = HistoryFixtures.windows(HistoryFixtures.turnoverOverview().replace("31.03.2026", "30.04.2026"));
        assertNotEquals(first, reader.read("a.csv", other).rows().stream().map(ImportedTrade::id).toList());
    }

    @Test void equalRowsOfOneFileStayTwoExecutions() {
        String row = "\"06.02.2026\";\"04.02.2026\";\"50\";\"Demo Discount-Call 1\";\"DEMO01\";\"EUR\";\"3,00\";\"150,00\";";
        byte[] content = HistoryFixtures.windows(HistoryFixtures.turnoverOverview().replace(row, row + "\r\n" + row));
        ImportPreview preview = readerFor(content).read("umsaetze.csv", content);
        assertEquals(4, preview.rows().size());
        assertEquals(4, preview.rows().stream().map(ImportedTrade::id).distinct().count());
    }

    @Test void detectsUtf8WithAndWithoutByteOrderMark() {
        byte[] plain = HistoryFixtures.turnoverOverview().getBytes(StandardCharsets.UTF_8);
        byte[] marked = new byte[plain.length + 3];
        marked[0] = (byte) 0xEF;
        marked[1] = (byte) 0xBB;
        marked[2] = (byte) 0xBF;
        System.arraycopy(plain, 0, marked, 3, plain.length);
        for (byte[] content : List.of(plain, marked)) {
            ImportPreview preview = readerFor(content).read("umsaetze.csv", content);
            assertEquals("UTF-8", preview.source().charset());
            assertEquals(3, preview.rows().size());
            assertEquals("Stück / Nom.", preview.columns().get(2));
        }
    }

    @Test void readsTheTaxDetailViewWithItsOwnReader() {
        byte[] content = HistoryFixtures.windows(HistoryFixtures.taxDetail());
        TradeExportReader reader = readerFor(content);
        assertEquals(ImportSource.Kind.TAX_DETAIL, reader.kind());

        ImportPreview preview = reader.read("steuer.csv", content);

        assertTrue(preview.committable());
        ImportedTrade sale = preview.rows().get(0);
        assertEquals(OrderDraft.Side.SELL, sale.side());
        assertAmount("120", sale.quantity());
        assertEquals(LocalDate.of(2026, 2, 13), sale.taxDate());
        assertEquals(LocalDate.of(2026, 2, 11), sale.tradeDate());
        assertEquals(null, sale.bookingDate());
        assertTrue(Money.eur("480").sameValue(sale.turnover()));
        assertTrue(Money.eur("220").sameValue(sale.reportedTaxResult().orElseThrow()));
        assertTrue(Money.eur("-58.03").sameValue(sale.taxes().orElseThrow()));
    }

    @Test void theTwoExportTypesDoNotRecogniseEachOther() {
        byte[] turnover = HistoryFixtures.windows(HistoryFixtures.turnoverOverview());
        byte[] tax = HistoryFixtures.windows(HistoryFixtures.taxDetail());
        assertEquals(1, readers.stream().filter(reader -> reader.recognises(turnover)).count());
        assertEquals(1, readers.stream().filter(reader -> reader.recognises(tax)).count());
        assertTrue(readers.stream().noneMatch(reader -> reader.recognises("Hallo;Welt\n1;2\n".getBytes(StandardCharsets.UTF_8))));
    }

    @Test void aMissingColumnBlocksTheImportAndIsNamed() {
        byte[] content = HistoryFixtures.windows(HistoryFixtures.turnoverOverview().replace("\"WKN\"", "\"Kennung\""));
        TradeExportReader turnover = readers.stream().filter(reader -> reader.kind() == ImportSource.Kind.TURNOVER_OVERVIEW).findFirst().orElseThrow();
        assertFalse(turnover.recognises(content));
        ImportPreview preview = turnover.read("umsaetze.csv", content);
        assertFalse(preview.committable());
        Finding finding = preview.problems().get(0);
        assertEquals(ComdirectExportReader.COLUMN_MISSING, finding.code());
        assertTrue(finding.message().contains("WKN oder ISIN"));
        assertTrue(preview.rows().isEmpty());
    }

    @Test void anUnreadableLineIsSkippedCountedAndReported() {
        byte[] content = HistoryFixtures.windows(HistoryFixtures.turnoverOverview().replace("\"3,00\"", "\"drei\""));
        ImportPreview preview = readerFor(content).read("umsaetze.csv", content);
        assertEquals(2, preview.rows().size());
        assertEquals(1, preview.skippedLines());
        assertTrue(Finding.contains(preview.problems(), ComdirectExportReader.LINE_UNREADABLE));
        assertTrue(preview.committable());
    }

    @Test void unknownColumnsAreNamedAndTimeOrderAndCostsAreTakenWhenPresent() {
        String text = String.join("\n",
                "Buchungstag;Geschäftstag;Uhrzeit;Stück;Bezeichnung;WKN;ISIN;Währung;Kurs;Umsatz;Kosten;Ordernummer;Bemerkung",
                "04.02.2026;02.02.2026;09:15:30;1.000;Demo Discount-Call 1;DEMO01;DE000DEMO011;EUR;2,02;2.020,00;3,90;A-1;frei",
                "Summe;;;;;;;;;2.020,00;;;");
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        ImportPreview preview = readerFor(content).read("umsaetze.csv", content);
        assertEquals(1, preview.rows().size());
        assertEquals(0, preview.skippedLines());
        ImportedTrade buy = preview.rows().get(0);
        assertAmount("1000", buy.quantity());
        assertEquals(Optional.of(LocalDateTime.of(2026, 2, 2, 9, 15, 30)), buy.executionTime());
        assertTrue(Money.eur("3.90").sameValue(buy.costs().orElseThrow()));
        assertEquals("A-1", buy.orderId());
        assertEquals("DE000DEMO011", buy.instrument().isin());
        assertEquals("", buy.account());
        Finding unknown = preview.problems().stream().filter(finding -> finding.code().equals(ComdirectExportReader.COLUMN_UNKNOWN)).findFirst().orElseThrow();
        assertTrue(unknown.message().contains("Bemerkung"));
    }

    @Test void aTransactionKindThatContradictsTheSignWinsAndIsReported() {
        String text = String.join("\n",
                "Geschäftstag;Vorgang;Stück;WKN;Kurs;Umsatz",
                "11.02.2026;Verkauf;120;DEMO01;4,00;480,00",
                "02.02.2026;Kauf;100;DEMO01;2,00;200,00");
        byte[] content = text.getBytes(StandardCharsets.UTF_8);
        ImportPreview preview = readerFor(content).read("umsaetze.csv", content);
        assertEquals(OrderDraft.Side.SELL, preview.rows().get(0).side());
        assertEquals(OrderDraft.Side.BUY, preview.rows().get(1).side());
        assertEquals(1, preview.problems().stream().filter(finding -> finding.code().equals(ComdirectExportReader.SIGN_AMBIGUOUS)).count());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "1.234,56 | 1234.56", "-12,5 | -12.5", "12,50- | -12.50", "1.000 | 1000", "2.020,00 EUR | 2020.00", "0,964 | 0.964",
            "1.5 | 1.5", "+3,90 | 3.90", "12 % | 12", "1.234.567 | 1234567"})
    void parsesGermanNumbers(String cell, String expected) {
        assertEquals(new BigDecimal(expected), ExportText.number(cell).orElseThrow());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {"'' | true", "-- | true", "- | true", "0 | false"})
    void blankCellsAndDashesAreNoNumber(String cell, boolean empty) {
        assertEquals(empty, ExportText.number(cell).isEmpty());
    }

    @Test void splitsQuotedCellsWithSemicolonsAndDoubledQuotes() {
        assertEquals(List.of("a;b", "say \"hi\"", "", "c"), ExportText.cells("\"a;b\";\"say \"\"hi\"\"\";;c;"));
    }
}
