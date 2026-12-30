package com.aresstack.aitrader.adapter.local.alerts;

import com.aresstack.aitrader.application.alerts.AlertStore.Stored;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonAlertStoreTest {
    private static final Instant NOW = Instant.parse("2026-03-02T11:30:00Z");
    private static final Instrument DEMO = new Instrument("DEMO-A", "Demo Industrie AG", "Xetra", "EUR", "DE000DEMO001", "DEMO01",
            new BigDecimal("0.01"), List.of("ETR", "FSE"), "DMO", "Aktie", "");
    private static final Listing XETRA = new Listing(new ListingId("DEMO-A@ETR"), "DEMO-A", "ETR", "Xetra", "EUR", BigDecimal.ONE);

    @TempDir Path folder;

    private static Stored full() {
        return new Stored("a1", DEMO, XETRA, "price", Map.of("side", "BELOW", "price", "98.50"), "unter die Unterstützung", "Handelsideen",
                "ideas:7", true, NOW.plusSeconds(86_400), true, false, NOW, new BigDecimal("100.20"), Map.of("side", "above"), NOW.plusSeconds(60),
                new AlertHit(NOW.plusSeconds(30), new BigDecimal("98.40"), "unter 98,50 €", "ist unter 98,50 € gefallen", "−1,8 % heute", true, false));
    }

    @Test void anAlarmComesBackAsItWasSaved() {
        Path file = folder.resolve("alerts").resolve("alerts.json");
        Stored bare = new Stored("a2", null, null, "time", Map.of("at", "2026-03-03T08:00:00Z"), "", "", "", false, null, false, true, NOW,
                null, Map.of(), null, null);
        new JsonAlertStore(file).save(List.of(full(), bare));
        assertEquals(List.of(full(), bare), new JsonAlertStore(file).load());
    }

    @Test void oneUnreadableAlarmDoesNotTakeTheOthersWithIt() throws Exception {
        Path file = folder.resolve("alerts.json");
        new JsonAlertStore(file).save(List.of(full()));
        String text = Files.readString(file);
        // An exchange name that is missing altogether, as if the file had been edited by hand.
        String broken = text.replace("\"alerts\" : [", "\"alerts\" : [ {\"id\":\"x\",\"last\":{\"time\":\"2026-03-02T11:30:00Z\",\"price\":\"viel\"}},");
        Files.writeString(file, broken);
        List<Stored> read = new JsonAlertStore(file).load();
        assertTrue(read.contains(full()), "the good one is still there");
        assertEquals(null, read.getFirst().last().price());
    }

    @Test void aFileOfANewerVersionIsLeftAlone() throws Exception {
        Path file = folder.resolve("alerts.json");
        Files.writeString(file, "{\"schema\": 9, \"data\": {\"alerts\": []}}");
        JsonAlertStore store = new JsonAlertStore(file);
        assertTrue(store.load().isEmpty());
        assertThrows(IllegalStateException.class, () -> store.save(List.of(full())));
        assertTrue(Files.readString(file).contains("\"schema\": 9"));
    }

    @Test void nothingSavedYetMeansNoAlarms() {
        assertTrue(new JsonAlertStore(folder.resolve("none.json")).load().isEmpty());
    }
}
