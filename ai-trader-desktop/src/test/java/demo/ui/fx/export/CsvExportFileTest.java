package demo.ui.fx.export;

import com.aresstack.aitrader.application.export.CsvOptions;
import com.aresstack.aitrader.application.export.CsvTable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** File output and value conversion without the JavaFX toolkit. */
class CsvExportFileTest {
    @Test void writesUtf8WithByteOrderMark(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("depot.csv");
        CsvTable table = new CsvTable(List.of("Instrument", "Kurs"),
                List.of(List.of("Müller & Söhne €", "12.50"), Arrays.asList("=Formel", null)));
        CsvExportDialog.write(file, table, CsvOptions.german());
        byte[] bytes = Files.readAllBytes(file);
        assertEquals((byte) 0xEF, bytes[0]);
        assertEquals((byte) 0xBB, bytes[1]);
        assertEquals((byte) 0xBF, bytes[2]);
        assertEquals("\uFEFFInstrument;Kurs\r\nMüller & Söhne €;12,50\r\n'=Formel;\r\n",
                new String(bytes, StandardCharsets.UTF_8));
    }

    @Test void derivesSafeFileNames() {
        assertTrue(CsvExportDialog.fileName("Watchlist DAX: Favoriten/1").matches("Watchlist_DAX_Favoriten_1_\\d{4}-\\d{2}-\\d{2}\\.csv"));
        assertTrue(CsvExportDialog.fileName("  ").startsWith("Export_"));
    }

    @Test void convertsDisplayValues() {
        assertNull(TableData.text("–"));
        assertNull(TableData.text(" "));
        assertNull(TableData.text(null));
        assertEquals("1234.5", TableData.text(new BigDecimal("1234.500")));
        assertEquals("1200", TableData.text(new BigDecimal("1.2E3")));
        assertEquals("abc", TableData.text(java.util.Optional.of("abc")));
        assertTrue(TableData.text(Instant.parse("2026-12-18T09:30:00Z")).matches("18\\.12\\.2026 \\d{2}:30:00"));
    }
}
