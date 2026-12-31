package demo.ui.fx.workspace;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.chart.template.ChartTemplateSet;
import com.aresstack.aitrader.application.chart.template.ChartTemplates;
import com.aresstack.aitrader.application.chart.template.ChartedKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.ComparisonSpec;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import demo.ui.fx.chart.StarterTemplates;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonChartTemplateStoreTest {
    private static final Set<Part> ALL = EnumSet.allOf(Part.class);
    /** As a newer version might write it. */
    private static final OverlaySpec UNKNOWN = new OverlaySpec("ZUKUNFT", Map.of("welle", "3"), false, "", "");

    @TempDir Path home;

    private JsonChartTemplateStore store(ChartTemplate... first) {
        return new JsonChartTemplateStore(home.resolve("chart-templates.json"), home.resolve("indicator-profiles.json"), List.of(first));
    }

    @Test void everythingAboutATemplateIsThereAgain() {
        ChartSettings look = new ChartSettings(ChartRange.SIX_MONTHS, AggregationPeriod.ONE_DAY, ChartStyle.LINE, false,
                List.of(new OverlaySpec("SMA", Map.of("period", "50.0"), true, "#26C6DA", "bell"), UNKNOWN),
                List.of(new ComparisonSpec("index:DAX", "DAX", "#9B6BFF", true)), false, true, List.of("double-top"), true, "open", 40);
        ChartTemplates templates = new ChartTemplates(store());
        ChartTemplate whole = templates.create("Alles „mit Zeichen“ äöü", ALL, look), part = templates.create("Nur Zeit", Set.of(Part.TIME), look);
        templates.setStart(ChartedKind.PRODUCT, whole.id());

        ChartTemplateSet again = store(StarterTemplates.all().toArray(ChartTemplate[]::new)).load();
        assertEquals(List.of(whole, part), again.templates(), "and nothing else: what comes with the program was there before the first change");
        assertEquals(Map.of(ChartedKind.PRODUCT, whole.id()), again.defaults());
        assertEquals(List.of(UNKNOWN), again.templates().getFirst().settings().overlays().stream().filter(overlay -> IndicatorSpec.fromOverlay(overlay).isEmpty()).toList(),
                "an indicator of a newer version survives");
    }

    @Test void theFirstStartHasOneTemplateForEachHorizon() {
        List<ChartTemplate> starters = StarterTemplates.all();
        ChartTemplates templates = new ChartTemplates(store(starters.toArray(ChartTemplate[]::new)));
        assertEquals(List.of("Am selben Tag", "Einige Tage", "Einige Wochen", "Mehrere Monate"), templates.all().stream().map(ChartTemplate::name).toList());
        assertEquals(Map.of(), templates.snapshot().defaults(), "new charts start as they always did");
        assertEquals(starters.size(), new HashSet<>(starters.stream().map(ChartTemplate::id).toList()).size());
        for (ChartTemplate starter : starters) {
            assertEquals(ALL, starter.parts());
            ChartSettings settings = starter.settings();
            assertTrue(settings.range().periods().contains(settings.period()));
            for (OverlaySpec overlay : settings.overlays()) assertEquals(overlay, IndicatorSpec.fromOverlay(overlay).orElseThrow().toOverlay(), "known, and written as a chart writes it");
        }
        assertFalse(Files.exists(home.resolve("chart-templates.json")), "nothing is written before something changes");

        templates.delete(starters.getFirst().id());
        assertEquals(3, store(starters.toArray(ChartTemplate[]::new)).load().templates().size(), "what was deleted stays away");
    }

    @Test void theIndicatorProfilesOfEarlierVersionsGoOnAsTemplates() throws Exception {
        String profiles = """
                {"schemaVersion": 1, "defaultId": "p2", "profiles": [
                  {"id": "p1", "name": "Trend", "indicators": [{"type": "SMA", "parameters": {"period": "50.0"}, "colour": "#FF8A3D"}, {"type": "VOLUME", "parameters": {}}]},
                  {"id": "p2", "name": "Ohne Volumen", "indicators": [{"type": "RSI", "parameters": {"period": "14.0"}}, {"type": "ZUKUNFT", "parameters": {"welle": "3"}}]},
                  {"id": "p3", "name": "  "}]}
                """;
        Files.writeString(home.resolve("indicator-profiles.json"), profiles);
        ChartTemplate starter = StarterTemplates.all().getFirst();
        ChartTemplates templates = new ChartTemplates(store(starter));

        ChartTemplate trend = templates.find("p1").orElseThrow(), other = templates.find("p2").orElseThrow();
        assertEquals(List.of(trend, other, starter), templates.all(), "the user's own first");
        assertEquals(Set.of(Part.INDICATORS), trend.parts(), "a profile held the indicators alone");
        ChartSettings chart = ChartSettings.defaults().withRange(ChartRange.ONE_YEAR).withStyle(ChartStyle.LINE).withShowVolume(false);
        assertEquals(chart.withShowVolume(true).withOverlays(List.of(new OverlaySpec("SMA", Map.of("period", "50.0"), false, "#FF8A3D", ""))), trend.applyTo(chart));
        assertEquals(chart.withShowVolume(true).withOverlays(List.of(new OverlaySpec("RSI", Map.of("period", "14.0")), UNKNOWN)), other.applyTo(chart),
                "a profile from before the volume was an indicator does not take it away");
        for (ChartedKind kind : ChartedKind.values()) assertEquals(other, templates.startOf(kind), "the profile every new chart started with, for all of them");

        templates.rename("p1", "Mein Trend");
        assertEquals(profiles, Files.readString(home.resolve("indicator-profiles.json")), "the old file stays as it was");
        assertEquals(List.of("Mein Trend", "Ohne Volumen", starter.name()), store(starter).load().templates().stream().map(ChartTemplate::name).toList());
    }

    @Test void aFileFromANewerVersionIsNeitherReadNorOverwritten() throws Exception {
        Path file = home.resolve("chart-templates.json");
        Files.writeString(file, "{\"schemaVersion\": 99, \"templates\": []}");
        ChartTemplates templates = new ChartTemplates(store());
        assertThrows(IllegalStateException.class, templates::all);
        assertThrows(IllegalStateException.class, () -> templates.create("Neu", ALL, ChartSettings.defaults()));
        assertTrue(Files.readString(file).contains("99"));
    }

    @Test void whatIsWrittenByHandIsReadWithPatience() throws Exception {
        Files.writeString(home.resolve("chart-templates.json"), """
                {"schemaVersion": 1, "defaults": {"SHARE": "gibt-es-nicht", "INDEX": "a", "ZUKUNFT": "a"}, "templates": [
                  {"id": "a", "name": "Eins", "parts": ["TIME", "ZUKUNFT"], "settings": {"range": "FIVE_DAYS", "period": "ONE_DAY", "style": "ZUKUNFT"}},
                  {"id": "a", "name": "Zwei", "parts": ["LOOK"]},
                  {"name": "Ohne Teile", "parts": []},
                  {"parts": ["TIME"]}]}
                """);
        ChartTemplateSet read = store().load();
        assertEquals(List.of("Eins", "Zwei"), read.templates().stream().map(ChartTemplate::name).toList());
        assertEquals(2, new HashSet<>(read.templates().stream().map(ChartTemplate::id).toList()).size(), "every template has an id of its own");
        assertEquals(Map.of(ChartedKind.INDEX, "a"), read.defaults());
        ChartSettings settings = read.templates().getFirst().settings();
        assertEquals(ChartRange.FIVE_DAYS, settings.range());
        assertTrue(ChartRange.FIVE_DAYS.periods().contains(settings.period()));
        assertEquals(ChartStyle.CANDLESTICK, settings.style());
    }
}
