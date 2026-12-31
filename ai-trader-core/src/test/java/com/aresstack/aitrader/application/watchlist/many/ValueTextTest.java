package com.aresstack.aitrader.application.watchlist.many;

import org.junit.jupiter.api.Test;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Lists and tables as people copy them: what in them is a security, and what belongs together. */
class ValueTextTest {
    // Numbers with a valid check digit that nobody has.
    private static final String A = "XX000DEMO1A4", B = "XX000DEMO1B2";

    /** Everything known about a value in one line: name|isin|wkn|symbol|group. */
    private static String told(WrittenValue value) {
        return String.join("|", value.name(), value.isin(), value.wkn(), value.symbol(), value.group()).replaceAll("\\|+$", "");
    }

    private static List<String> read(String text) {
        return said(ValueText.read(text));
    }

    private static List<String> said(ValueText.Content content) {
        return content.values().stream().map(ValueTextTest::told).toList();
    }

    @Test void theInventedNumbersAreValid() {
        assertTrue(com.aresstack.aitrader.domain.Isin.valid(A), A);
        assertTrue(com.aresstack.aitrader.domain.Isin.valid(B), B);
    }

    @Test void oneValuePerLine() {
        assertEquals(List.of("Demo Chemie", "||DEMO1A", "|" + A, "Demo Bank AG"), read("Demo Chemie\n\nDEMO1A\r\n  " + A + "  \nDemo Bank AG\n"));
    }

    @Test void bulletsAndNumberingAreNotPartOfTheName() {
        assertEquals(List.of("Demo Chemie", "Demo Bank", "Demo Pharma", "3D Systems"), read("1. Demo Chemie\n2) Demo Bank\n- Demo Pharma\n• 3D Systems"));
    }

    @Test void numbersBesideTheNameBelongToIt() {
        assertEquals(List.of("Demo Chemie AG||DEMO1A"), read("Demo Chemie AG (DEMO1A)"));
        assertEquals(List.of("Demo Chemie AG||DEMO1A"), read("DEMO1A Demo Chemie AG"));
        assertEquals(List.of("Demo Chemie AG|" + A + "|DEMO1A"), read("Demo Chemie AG, WKN: DEMO1A, ISIN: " + A));
        assertEquals(List.of("Demo Chemie AG|" + A), read("Demo Chemie AG - " + A));
        assertEquals(List.of("Demo Corp.|||DMO"), read("Demo Corp. (NASDAQ: DMO)"));
    }

    @Test void severalInOneLine() {
        assertEquals(List.of("Demo Chemie", "Demo Bank", "Demo Pharma"), read("Demo Chemie, Demo Bank und Demo Pharma"));
        assertEquals(List.of("Demo Chemie", "Demo Bank"), read("Demo Chemie; Demo Bank"));
        assertEquals(List.of("||DEMO1A", "||DEMO1B", "||DEMO1C"), read("DEMO1A DEMO1B DEMO1C"));
        assertEquals(List.of("||700001", "||700002"), read("700001,700002"));
        assertEquals(List.of("Demo Chemie||DEMO1A", "Demo Bank||DEMO1B"), read("Demo Chemie, DEMO1A, Demo Bank, DEMO1B"));
        assertEquals(List.of("Demo Chemie||DEMO1A", "Demo Bank||DEMO1B"), read("DEMO1A Demo Chemie, DEMO1B Demo Bank"));
        assertEquals(List.of("Demo Chemie||DEMO1A", "Demo Bank||DEMO1B"), read("DEMO1A; Demo Chemie; DEMO1B; Demo Bank"));
    }

    @Test void inAListMadeForItEveryPartStandsForItself() {
        assertEquals(List.of("Demo Chemie", "||DEMO1B", "Demo Bank||DEMO1A", "Demo.com Inc."), said(ValueText.each("Demo Chemie, DEMO1B, Demo Bank (DEMO1A), Demo.com, Inc.")));
        assertEquals(List.of("Demo Chemie||||Chemie", "||DEMO1B||Banken", "Demo Bank||||Banken"), said(ValueText.each("Chemie:\nDemo Chemie\nBanken:\nDEMO1B, Demo Bank")));
    }

    @Test void theLegalFormBehindACommaIsNoValueOfItsOwn() {
        assertEquals(List.of("Demo.com Inc.", "Demo Software Corp. Class A"), read("Demo.com, Inc.\nDemo Software, Corp. Class A"));
    }

    @Test void pricesBehindANameAreLeftAlone() {
        assertEquals(List.of("Demo Chemie AG", "Demo Bank AG"), read("Demo Chemie AG 120,50 € +1,2 %\nDemo Bank AG 7,85 € −0,4 %"));
    }

    @Test void aLineWithAColonNamesTheGroup() {
        assertEquals(List.of("Demo Chemie||||Chemie", "Demo Farben||||Chemie", "Demo Bank||||Banken"), read("Chemie:\nDemo Chemie\nDemo Farben\n\nBanken:\nDemo Bank"));
    }

    @Test void aTableWithTitles() {
        String table = "Name;WKN;ISIN;Kurs;Veränderung\nDemo Chemie AG;DEMO1A;" + A + ";\"1.120,50\";+1,2 %\nDemo Bank AG;DEMO1B;;7,85;-0,4 %\nSumme;;;1.128,35;\n";
        assertEquals(List.of("Demo Chemie AG|" + A + "|DEMO1A", "Demo Bank AG||DEMO1B"), read(table));
    }

    @Test void theOwnExportComesBackWithItsGroups() {
        String table = "Gruppe;WKN;Name;Kurs;Hinweis\r\nChemie;DEMO1A;Demo Chemie AG;120,5;Zahlen heute Abend\r\n;DEMO1B;Demo Bank AG;7,85;\r\n";
        assertEquals(List.of("Demo Chemie AG||DEMO1A||Chemie", "Demo Bank AG||DEMO1B"), read(table));
    }

    @Test void theTitlesMayFollowSomeLinesAboutTheFile() {
        String table = "\"Musterliste vom 28.12.2026\"\n\n\"Bezeichnung\";\"WKN\";\"Stück\"\n\"Demo Chemie AG\";\"DEMO1A\";\"100\"\n\"Demo Bank AG\";\"DEMO1B\";\"5\"";
        assertEquals(List.of("Demo Chemie AG||DEMO1A", "Demo Bank AG||DEMO1B"), read(table));
    }

    @Test void englishTablesWithCommas() {
        String table = "Ticker,Company,Weight (%)\nDMOA,\"Demo Software, Inc.\",12.5\nDMOB,Demo Chips Corp,8.1";
        assertEquals(List.of("Demo Software, Inc.|||DMOA", "Demo Chips Corp|||DMOB"), read(table));
    }

    @Test void aSingleColumnWithItsTitle() {
        assertEquals(List.of("|" + A, "|" + B), read("ISIN\n" + A + "\n" + B));
        assertEquals(List.of("||DEMO1A", "||DEMO1B"), read("WKN\n=\"DEMO1A\"\n'DEMO1B"));
    }

    @Test void nameAndNumberInOneColumn() {
        assertEquals(List.of("Demo Chemie AG||DEMO1A"), read("Name / WKN;Kurs\nDemo Chemie AG (DEMO1A);120,50"));
    }

    @Test void aTableWithoutTitles() {
        assertEquals(List.of("Demo Chemie AG||DEMO1A", "Demo Bank AG||DEMO1B"), read("DEMO1A\tDemo Chemie AG\tChemie\t120,50\nDEMO1B\tDemo Bank AG\tBanken\t7,85"));
        assertEquals(List.of("Demo Software Inc.|||DMOA", "Demo Chips Corp.|||DMOB"), read("DMOA\tDemo Software Inc.\t120.50\t+1.2%\nDMOB\tDemo Chips Corp.\t7.85\t-0.4%"));
        assertEquals(List.of("Demo Chemie AG|" + A, "Demo Bank AG|" + B), read("Demo Chemie AG," + A + ",120.5\nDemo Bank AG," + B + ",7.85"));
    }

    @Test void aRowCopiedFromASpreadsheetHoldsSeveral() {
        assertEquals(List.of("Demo Chemie", "Demo Bank", "Demo Pharma"), read("Demo Chemie\tDemo Bank\tDemo Pharma"));
    }

    @Test void eachValueOnce() {
        assertEquals(List.of("Demo Chemie||DEMO1A", "Demo Bank"), read("Demo Chemie DEMO1A\nDemo Bank\nDEMO1A\ndemo bank"));
    }

    @Test void whatWasWrittenIsQuoted() {
        List<WrittenValue> values = ValueText.read("Demo Chemie AG (DEMO1A)\nDEMO1B").values();
        assertEquals(List.of("Demo Chemie AG (DEMO1A)", "DEMO1B"), values.stream().map(WrittenValue::text).toList());
    }

    @Test void sentencesAreNoValues() {
        assertEquals(List.of(), read("Die Aktie der Demo Chemie AG hat gestern nach guten Zahlen deutlich zugelegt und steht vor einem neuen Hoch."));
        assertEquals(List.of(), read("12,5\n30.12.2026\n-\n"));
        assertEquals(List.of(), read("https://www.example.com/aktien/demo"));
        assertEquals(List.of("Demo Chemie AG"), read("Demo Chemie AG https://example.com/demo-chemie"));
        assertEquals(List.of(), read(""));
        assertEquals(List.of(), read(null));
    }

    @Test void nobodyLooksThroughThousands() {
        ValueText.Content content = ValueText.read(IntStream.range(0, 230).mapToObj(i -> "Demo Nummer " + i).collect(Collectors.joining("\n")));
        assertEquals(ValueText.MOST, content.values().size());
        assertEquals(30, content.beyond());
    }

    @Test void filesInEveryUsualEncoding() {
        String text = "Name\nDemo Rück €";
        assertEquals(text, ValueText.decode(text.getBytes(StandardCharsets.UTF_8)));
        assertEquals(text, ValueText.decode(("\uFEFF" + text).getBytes(StandardCharsets.UTF_8)));
        assertEquals(text, ValueText.decode(("\uFEFF" + text).getBytes(StandardCharsets.UTF_16LE)));
        assertEquals(text, ValueText.decode(text.getBytes(Charset.forName("windows-1252"))));
    }

    @Test void whatIsTypedForOneValueIsOne() {
        assertEquals("Demo Chemie|||", String.join("|", WrittenValue.of("Demo Chemie").name(), "", "", ""));
        assertEquals("DEMO1A", WrittenValue.of("DEMO1A").wkn());
        // Nothing gets lost when it reads like two.
        assertEquals("Demo Chemie, Demo Bank", WrittenValue.of("Demo Chemie, Demo Bank").name());
    }
}
