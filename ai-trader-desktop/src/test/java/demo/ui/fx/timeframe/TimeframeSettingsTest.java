package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class TimeframeSettingsTest {
    @Test void persistsAndReloadsPreferencesAndTellsListeners(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("timeframes.json");
        TimeframeSettings settings = TimeframeSettings.get();
        settings.install(file);
        assertTrue(settings.preferences().isDefault(), "no file yet: defaults");
        List<TimeframePreferences> heard = new ArrayList<>();
        var subscription = settings.onChange(heard::add);
        try {
            TimeframePreferences custom = TimeframePreferences.defaults()
                    .withEnabled(Timeframe.TWO_YEARS, false)
                    .withColour(Timeframe.ONE_DAY, "#00FF00")
                    .withLayer(com.aresstack.aitrader.analysis.reference.AnalysisLayer.ZONES, false)
                    .withLayer(com.aresstack.aitrader.analysis.reference.AnalysisLayer.EXTRA_AVERAGES, true);
            settings.update(custom);
            assertEquals(1, heard.size());
            assertEquals(custom, heard.get(0));
            String json = Files.readString(file);
            assertTrue(json.contains("\"ONE_DAY\" : \"#00FF00\""), json);
            assertFalse(json.contains("TWO_YEARS"), "disabled timeframes are absent from the enabled list: " + json);
            assertEquals(custom, TimeframeSettings.load(file), "round trip including the reference layers");
            assertTrue(json.contains("EXTRA_AVERAGES") && !json.contains("ZONES"), json);
            Files.writeString(file, "{\"schemaVersion\":1,\"enabled\":[\"ONE_DAY\",\"GONE\"],\"colours\":{\"GONE\":\"#000000\"}}");
            TimeframePreferences tolerant = TimeframeSettings.load(file);
            assertEquals(List.of(Timeframe.ONE_DAY), tolerant.enabledLongestFirst(), "unknown names are dropped");
            Files.writeString(file, "{\"enabled\":[]}");
            assertTrue(TimeframeSettings.load(file).isDefault(), "a file that disables everything falls back to the defaults");
            Files.writeString(file, "not json");
            assertTrue(TimeframeSettings.load(file).isDefault());
        } finally {
            subscription.close();
            settings.update(TimeframePreferences.defaults());
            settings.install(directory.resolve("unused.json"));
        }
    }
}
