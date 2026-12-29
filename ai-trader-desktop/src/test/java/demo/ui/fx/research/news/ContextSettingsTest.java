package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class ContextSettingsTest {
    @Test void choiceSurvivesARestartAndHoldsNoKey(@TempDir Path folder) throws Exception {
        Path file = folder.resolve("context.json");
        ContextSettings settings = new ContextSettings(file);
        assertTrue(settings.enabled("gdelt"));
        assertEquals("", settings.argos());

        settings.save(Map.of("gdelt", false, "marketaux", true), " http://127.0.0.1:8085/ ");

        ContextSettings again = new ContextSettings(file);
        assertFalse(again.enabled("gdelt"));
        assertTrue(again.enabled("marketaux"));
        assertTrue(again.enabled("finnhub"));
        assertEquals("http://127.0.0.1:8085/", again.argos());
        assertFalse(Files.readString(file).toLowerCase().contains("token"));
        assertThrows(IllegalArgumentException.class, () -> again.save(Map.of(), "argos.local:8085"));
        assertEquals("http://127.0.0.1:8085/", again.argos());
    }

    @Test void aProviderSwitchedOffIsNotAsked(@TempDir Path folder) {
        ContextSettings settings = new ContextSettings(folder.resolve("context.json"));
        int[] asked = {0};
        ExternalNewsPort source = new ExternalNewsPort() {
            @Override public String provider() { return "gdelt"; }
            @Override public String label() { return "GDELT"; }
            @Override public List<ExternalNewsItem> marketNews(Instant now) { asked[0]++; return List.of(); }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) { asked[0]++; return List.of(); }
        };
        ExternalNewsPort switched = MarketIntel.switched(source, settings);
        switched.marketNews(Instant.EPOCH);
        settings.save(Map.of("gdelt", false), "");
        assertThrows(ExternalNewsPort.SwitchedOff.class, () -> switched.marketNews(Instant.EPOCH));
        assertThrows(ExternalNewsPort.SwitchedOff.class, () -> switched.companyNews("DEMO", Instant.EPOCH));
        assertEquals(1, asked[0]);
        assertEquals("ausgeschaltet", switched.accessNote());
    }

    @Test void companyFiguresFollowTheSwitchOfTheirProvider(@TempDir Path folder) {
        ContextSettings settings = new ContextSettings(folder.resolve("context.json"));
        int[] asked = {0};
        var source = new com.aresstack.aitrader.application.context.CompanyFactsPort() {
            @Override public String provider() { return "finnhub"; }
            @Override public String label() { return "Finnhub"; }
            @Override public List<Part> facts(String symbol) { asked[0]++; return List.of(); }
        };
        var switched = MarketIntel.switched(source, settings);
        switched.facts("DEMO");
        settings.save(Map.of("finnhub", false), "");
        assertEquals("ausgeschaltet", assertThrows(IllegalStateException.class, () -> switched.facts("DEMO")).getMessage());
        assertEquals(1, asked[0]);
    }
}
