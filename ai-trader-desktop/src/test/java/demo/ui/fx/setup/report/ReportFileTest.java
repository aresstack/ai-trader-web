package demo.ui.fx.setup.report;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/** The file a report becomes. */
class ReportFileTest {
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 3, 2, 14, 5, 31);
    @TempDir Path folder;

    @Test void everythingStandsInOneFileInTheOrderGiven() throws IOException {
        Path file = ReportFile.write(folder, NOW, List.of(ReportFile.Part.text("beschreibung.txt", List.of("Das Menü bleibt leer.", "Größe egal")),
                new ReportFile.Part(ReportFile.picture(1), out -> out.write(new byte[] {1, 2, 3}))));
        assertEquals("AiTrader-Bericht-2026-03-02-1405.zip", file.getFileName().toString());
        Map<String, byte[]> inside = unpacked(file);
        assertEquals(List.of("beschreibung.txt", "bild-1.png"), List.copyOf(inside.keySet()));
        assertEquals(List.of("Das Menü bleibt leer.", "Größe egal"), new String(inside.get("beschreibung.txt"), StandardCharsets.UTF_8).lines().toList());
        assertArrayEquals(new byte[] {1, 2, 3}, inside.get("bild-1.png"));
    }

    @Test void aSecondReportInTheSameMinuteDoesNotReplaceTheFirst() throws IOException {
        List<ReportFile.Part> parts = List.of(ReportFile.Part.text("zustand.txt", List.of("-")));
        ReportFile.write(folder, NOW, parts);
        assertEquals("AiTrader-Bericht-2026-03-02-1405-2.zip", ReportFile.write(folder, NOW, parts).getFileName().toString());
        assertEquals("AiTrader-Bericht-2026-03-02-1405-3.zip", ReportFile.write(folder, NOW, parts).getFileName().toString());
    }

    @Test void halfAFileDoesNotStayBehind() throws IOException {
        List<ReportFile.Part> parts = List.of(ReportFile.Part.text("zustand.txt", List.of("-")), new ReportFile.Part("bild-1.png", out -> {
            throw new IOException("the disk is full");
        }));
        assertThrows(IOException.class, () -> ReportFile.write(folder, NOW, parts));
        try (Stream<Path> left = Files.list(folder)) {
            assertEquals(List.of(), left.toList());
        }
    }

    @Test void theFolderIsMadeWhenItIsMissing() throws IOException {
        Path missing = folder.resolve("Downloads");
        assertEquals(missing, ReportFile.write(missing, NOW, List.of(ReportFile.Part.text("zustand.txt", List.of("-")))).getParent());
    }

    static Map<String, byte[]> unpacked(Path file) throws IOException {
        Map<String, byte[]> inside = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(file))) {
            for (ZipEntry entry; (entry = zip.getNextEntry()) != null; ) inside.put(entry.getName(), zip.readAllBytes());
        }
        return inside;
    }
}
