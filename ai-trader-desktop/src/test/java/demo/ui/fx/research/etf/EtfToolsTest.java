package demo.ui.fx.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfArea;
import demo.ui.fx.research.screener.DemoMarkets;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the advisors get to know about funds without any window. */
class EtfToolsTest {
    private final DemoMarkets demo = DemoMarkets.open(DemoMarkets.EVENING);

    @AfterEach void close() {
        demo.close();
    }

    @Test void theFundsOfAnAreaComeWithWhatMattersAboutThem(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        String text = EtfTools.found(desk, "Welt", "");
        assertTrue(text.startsWith("7 ETFs zu „Welt“"), text);
        String first = text.lines().skip(1).findFirst().orElseThrow();
        assertTrue(first.startsWith("Demo MSCI World: ISIN "), first);
        for (String part : new String[] {"Index Demo MSCI World", "Kosten 0,20 % im Jahr", "Größe 48,2 Mrd. $", "thesaurierend", "% in einem Jahr"}) assertTrue(first.contains(part), part + " in " + first);

        String paying = EtfTools.found(desk, "Welt", "ausschüttend");
        assertTrue(paying.startsWith("2 ETFs"), paying);
        assertFalse(paying.contains("thesaurierend"), paying);
        assertEquals("Zu „Gold“ gibt es 2 ETFs, aber keinen, der ausschüttet.", EtfTools.found(desk, "Gold", "ausschüttend"));
        String one = desk.funds(EtfArea.GOLD).getFirst().isin();
        assertEquals("Zu „" + one + "“ gibt es einen ETF, aber keinen, der ausschüttet.", EtfTools.found(desk, one, "ausschüttend"));
    }

    @Test void withoutATextItNamesTheAreasAndForAnUnknownOneToo(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        desk.show("test", EtfArea.WORLD);
        desk.prices(desk.funds(EtfArea.WORLD), Duration.ofSeconds(20));
        String overview = EtfTools.found(desk, "", "");
        assertTrue(overview.contains("Regionen: Welt ") && overview.contains("Technologie") && overview.contains("Gold"), overview);
        String unknown = EtfTools.found(desk, "Gibt es nicht", "");
        assertTrue(unknown.startsWith("Zu „Gibt es nicht“ gibt es keinen ETF.") && unknown.contains("Welt, USA"), unknown);
    }

    @Test void severalFundsAreLaidSideBySide(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        String text = EtfTools.compared(desk, "Demo MSCI World, Muster All-World, Gibt es nicht");
        assertTrue(text.contains("Demo MSCI World UCITS ETF thesaurierend, ISIN"), text);
        assertTrue(text.contains("Muster All-World UCITS ETF thesaurierend, ISIN"), text);
        assertTrue(text.contains("5 Jahre") && text.contains("größter Rückgang im letzten Jahr −"), text);
        assertTrue(text.contains("Prozentpunkte hinter seinem Index „Demo MSCI World“ zurück"), text);
        assertTrue(text.contains("Größte Positionen, zusammen "), text);
        assertTrue(text.contains("haben alle gemeinsam: "), text);
        assertTrue(text.endsWith("Nicht gefunden: „Gibt es nicht“."), text);
    }

    @Test void whatCannotBeComparedIsSaid(@TempDir Path folder) {
        EtfDesk desk = EtfFixtures.desk(demo, folder);
        assertEquals("Welche ETFs sollen verglichen werden? Es braucht ISINs oder Namen.", EtfTools.compared(desk, " , "));
        assertEquals("Kein ETF gefunden zu „Gibt es nicht“.", EtfTools.compared(desk, "Gibt es nicht"));
    }
}
