package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.many.ManyValues.Count;
import com.aresstack.aitrader.application.watchlist.many.ValueText;
import com.aresstack.aitrader.application.watchlist.many.WrittenValue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is brought along for a watchlist, and what the preview says about it. */
class PastedTest {
    @TempDir Path folder;

    @Test void aTableOfAnotherProgramIsRead() throws Exception {
        Path file = write("Meine_Werte 2026.csv", "Bezeichnung;WKN;Gruppe\r\nMüller Röhren AG;DEMO11;Stahl\r\nDemo Chemie AG;DEMO12;\r\n", Charset.forName("windows-1252"));
        Pasted read = new Pasted("", file).read();
        assertEquals(List.of("Müller Röhren AG", "Demo Chemie AG"), read.values().values().stream().map(WrittenValue::name).toList());
        assertEquals("Meine Werte 2026", read.title(), "the list that is made of it is called like the file");
        assertEquals("", new Pasted("Demo Chemie AG", null).title());
    }

    @Test void whatIsNoListIsSaidInWords() throws Exception {
        assertEquals("„Ordner“ ist ein Ordner. Gebraucht wird eine CSV- oder Textdatei.", refused(Files.createDirectory(folder.resolve("Ordner"))));
        assertEquals("„weg.csv“ lässt sich nicht öffnen.", refused(folder.resolve("weg.csv")));
        assertTrue(refused(write("Depot.xlsx", "PK\u0003\u0004irgendetwas", StandardCharsets.ISO_8859_1)).startsWith("„Depot.xlsx“ ist keine Textdatei."));
        assertTrue(refused(write("Bild.csv", "\u0089PNG\0\0\0", StandardCharsets.ISO_8859_1)).startsWith("„Bild.csv“ ist keine Textdatei."));
        assertEquals("„viel.csv“ ist zu groß für eine Liste von Wertpapieren.", refused(write("viel.csv", "x".repeat(4_000_001), StandardCharsets.US_ASCII)));
    }

    private Path write(String name, String text, Charset charset) throws IOException {
        return Files.write(folder.resolve(name), text.getBytes(charset));
    }

    private static String refused(Path file) {
        return assertThrows(IOException.class, () -> new Pasted("", file).read()).getMessage();
    }

    @Test void thePreviewSaysWhatWillHappen() {
        assertEquals("3 von 12 gesucht.", said(12, 9, 3, 0, 0, 3));
        assertEquals("Alle 12 kommen auf die Liste.", said(12, 0, 12, 0, 0, 12));
        assertEquals("Der Wert kommt auf die Liste.", said(1, 0, 1, 0, 0, 1));
        assertEquals("1 von 3 kommt auf die Liste.", said(3, 0, 2, 0, 0, 1));
        assertEquals("8 von 10 kommen auf die Liste, 2 davon bitte prüfen.", said(10, 0, 9, 2, 0, 8));
        assertEquals("8 von 10 kommen auf die Liste, einen davon bitte prüfen, einer nicht gesucht.", said(10, 0, 9, 1, 1, 8));
        assertEquals("Alle 2 kommen auf die Liste, bitte prüfen.", said(2, 0, 2, 2, 0, 2));
        assertEquals("Nichts davon kommt auf die Liste.", said(4, 0, 0, 0, 0, 0));
        assertEquals("Noch nicht gesucht.", said(4, 0, 0, 0, 4, 0));
        assertEquals("Alle 200 kommen auf die Liste. 7 weitere passen nicht mehr hinein, mehr als " + ValueText.MOST + " auf einmal gehen nicht.",
                ManyValuesDialog.said(new Count(200, 0, 200, 0, 0, 200), 7));
    }

    private static String said(int all, int searching, int found, int doubtful, int failed, int joining) {
        return ManyValuesDialog.said(new Count(all, searching, found, doubtful, failed, joining), 0);
    }
}
