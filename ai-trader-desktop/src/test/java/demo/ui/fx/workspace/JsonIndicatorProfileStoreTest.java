package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.profiles.IndicatorProfile;
import com.aresstack.aitrader.application.profiles.IndicatorProfileSet;
import com.aresstack.aitrader.application.profiles.IndicatorProfiles;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class JsonIndicatorProfileStoreTest {
    private static final List<OverlaySpec> TREND = List.of(
            new OverlaySpec("SMA", Map.of("period", "50.0")),
            new OverlaySpec("MACD", Map.of("fast", "12.0", "slow", "26.0", "signal", "9.0")));

    @Test void profilesSurviveARestart(@TempDir Path directory) {
        Path file = directory.resolve("indicator-profiles.json");
        IndicatorProfiles first = new IndicatorProfiles(new JsonIndicatorProfileStore(file));
        IndicatorProfile trend = first.create("Trend", TREND);
        first.create("Leer", List.of());
        first.setDefault(trend.id());

        IndicatorProfiles restarted = new IndicatorProfiles(new JsonIndicatorProfileStore(file));
        assertEquals(List.of("Trend", "Leer"), restarted.all().stream().map(IndicatorProfile::name).toList());
        assertEquals(TREND, restarted.find(trend.id()).orElseThrow().indicators(), "order and parameters kept");
        assertEquals(trend.id(), restarted.defaultProfile().orElseThrow().id());
    }

    @Test void missingFileIsEmpty(@TempDir Path directory) {
        assertEquals(IndicatorProfileSet.empty(), new JsonIndicatorProfileStore(directory.resolve("none.json")).load());
    }

    @Test void migratesLooseEntriesAndKeepsUnknownIndicatorsVerbatim(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("indicator-profiles.json");
        // No schema version, an entry without id, a duplicate id, a nameless entry, numbers as parameters,
        // an indicator type and a display option from a later version, and a dangling default.
        Files.writeString(file, """
                {"defaultId": "gone", "profiles": [
                  {"name": "Alt", "indicators": [{"type": "SMA", "parameters": {"period": 20}},
                                                 {"type": "ICHIMOKU", "parameters": {"tenkan": "9", "colour": "#ff0000"}},
                                                 {"parameters": {"period": "5"}}]},
                  {"id": "x", "name": "Eins"},
                  {"id": "x", "name": "Zwei"},
                  {"id": "y", "name": "  "}
                ]}
                """);
        JsonIndicatorProfileStore store = new JsonIndicatorProfileStore(file);
        IndicatorProfileSet loaded = store.load();
        assertEquals(List.of("Alt", "Eins", "Zwei"), loaded.profiles().stream().map(IndicatorProfile::name).toList());
        assertEquals(3, loaded.profiles().stream().map(IndicatorProfile::id).distinct().count(), "ids made unique");
        assertNull(loaded.defaultId(), "default pointing nowhere is dropped");
        assertEquals(List.of(new OverlaySpec("SMA", Map.of("period", "20")),
                new OverlaySpec("ICHIMOKU", Map.of("tenkan", "9", "colour", "#ff0000"))), loaded.profiles().get(0).indicators());

        store.save(loaded);
        assertEquals(loaded, store.load(), "migrated file round-trips");
        assertTrue(Files.readString(file).contains("\"schemaVersion\" : 1"));
    }

    @Test void refusesFilesFromANewerVersion(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("indicator-profiles.json");
        Files.writeString(file, "{\"schemaVersion\": 99, \"profiles\": []}");
        assertThrows(IllegalStateException.class, () -> new JsonIndicatorProfileStore(file).load());
    }
}
