package com.aresstack.aitrader.application.export;

import org.junit.jupiter.api.Test;

import java.io.StringWriter;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** CSV output with synthetic quotes and positions; no broker data. */
class CsvWriterTest {
    private static final CsvTable POSITIONS = new CsvTable(
            List.of("Instrument", "Menge", "Einstand", "Notiz"),
            List.of(List.of("Synthetic AG", "10", "123.45", "Kauf; Teil 1"),
                    Arrays.asList("Muster \"Fonds\"", "2.5", null, "Zeile 1\nZeile 2"),
                    List.of("Kurz")));

    @Test void writesGermanSpreadsheetFormat() {
        String csv = CsvWriter.write(POSITIONS, CsvOptions.german());
        assertEquals("Instrument;Menge;Einstand;Notiz\r\n"
                + "Synthetic AG;10;123,45;\"Kauf; Teil 1\"\r\n"
                + "\"Muster \"\"Fonds\"\"\";2,5;;\"Zeile 1\nZeile 2\"\r\n"
                + "Kurz;;;\r\n", csv);
    }

    @Test void writesRfc4180WithDecimalPoint() {
        String csv = CsvWriter.write(POSITIONS, CsvOptions.international());
        assertTrue(csv.startsWith("Instrument,Menge,Einstand,Notiz\r\n"));
        assertTrue(csv.contains("Synthetic AG,10,123.45,Kauf; Teil 1\r\n"));
        assertTrue(csv.contains("\"Muster \"\"Fonds\"\"\",2.5,,\"Zeile 1\nZeile 2\"\r\n"));
    }

    @Test void omitsHeaderOnRequest() {
        String csv = CsvWriter.write(POSITIONS, new CsvOptions('\t', false, false));
        assertTrue(csv.startsWith("Synthetic AG\t10\t123.45\tKauf; Teil 1\r\n"));
    }

    @Test void quotesDecimalCommaWhenCommaIsTheDelimiter() {
        CsvTable table = new CsvTable(List.of("Kurs"), List.of(List.of("1.5")));
        assertEquals("Kurs\r\n\"1,5\"\r\n", CsvWriter.write(table, new CsvOptions(',', true, true)));
    }

    @Test void neutralisesFormulaInjection() {
        CsvOptions options = CsvOptions.german();
        assertEquals("'=HYPERLINK(\"\"x\"\")", CsvWriter.field("=HYPERLINK(\"x\")", options).replaceAll("^\"|\"$", ""));
        assertEquals("'+cmd", CsvWriter.field("+cmd", options));
        assertEquals("'-2+3", CsvWriter.field("-2+3", options));
        assertEquals("'@SUM(A1)", CsvWriter.field("@SUM(A1)", options));
        assertEquals("'\tTab", CsvWriter.field("\tTab", options));
        assertEquals("-1,5", CsvWriter.field("-1.5", options));
        assertEquals("+2", CsvWriter.field("+2", options));
        assertEquals("+1,23", CsvWriter.field("+1,23", options).replace("\"", ""));
        assertEquals("-12%", CsvWriter.field("-12%", options));
        assertEquals("'-1-1", CsvWriter.field("-1-1", options));
        assertEquals("", CsvWriter.field(null, options));
    }

    @Test void writesThroughWriter() {
        StringWriter target = new StringWriter();
        CsvWriter.write(new CsvTable(List.of("Ä", "ß"), List.of(List.of("ö", "€"))), CsvOptions.german(), target);
        assertEquals("Ä;ß\r\nö;€\r\n", target.toString());
    }

    @Test void rejectsQuoteAsDelimiter() {
        assertThrows(IllegalArgumentException.class, () -> new CsvOptions('"', true, false));
    }
}
