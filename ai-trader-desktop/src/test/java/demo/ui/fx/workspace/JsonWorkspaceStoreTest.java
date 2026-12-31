package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.timesales.TradeFilter;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PerspectiveSet;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WindowPlacement;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.TabConfiguration;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class JsonWorkspaceStoreTest {
    @Test void remembersWhichTemplatesTheUserAlreadyGot(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        WorkspaceConfiguration market = new WorkspaceConfiguration("market", "Markt", ToolArrangement.empty(), List.of(), Map.of());
        store.save(new PerspectiveSet(List.of(market), "market", List.of("market", "today")));
        assertEquals(List.of("market", "today"), store.load().introduced());

        // A file from before the record: its owner had the first templates, whatever is left of them.
        Files.writeString(file, "{\"schemaVersion\":3,\"activeId\":\"market\",\"perspectives\":[{\"id\":\"market\",\"name\":\"Markt\"}]}");
        assertTrue(store.load().introduced().containsAll(List.of("market", "analysis", "world")));
        assertFalse(store.load().introduced().contains("today"));
    }

    @Test void restoresNewsFiltersPerPanelAndToleratesOldFiles(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        var filtered = new PanelSettings.NewsSettings(StoryFilter.Scope.IMPORTANT, "", com.aresstack.aitrader.domain.NewsPeriod.ONE_WEEK,
                java.util.Set.of("dpa", ""), java.util.Set.of("Zinsen", "Chips"));
        WorkspaceConfiguration market = new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(new PanelConfiguration(PanelKind.NEWS, "A", filtered, 0, 0),
                        new PanelConfiguration(PanelKind.NEWS, "B", new PanelSettings.NewsSettings(StoryFilter.Scope.MINE), 0, 1)),
                Map.of());
        store.save(new PerspectiveSet(List.of(market), "p1"));
        List<PanelConfiguration> panels = store.load().perspectives().get(0).panels();
        assertEquals(filtered, panels.get(0).settings());
        assertEquals(new PanelSettings.NewsSettings(StoryFilter.Scope.MINE), panels.get(1).settings());

        Files.writeString(file, Files.readString(file)
                .replace("\"ONE_WEEK\"", "\"UNKNOWN\""));
        var tolerant = (PanelSettings.NewsSettings) store.load().perspectives().get(0).panels().get(0).settings();
        assertEquals(com.aresstack.aitrader.domain.NewsPeriod.ALL, tolerant.period(), "unknown periods fall back");
        assertEquals(java.util.Set.of("dpa", ""), tolerant.sources());

        // Before the choice of a scope a window either kept to its security or showed everything.
        Files.writeString(file, Files.readString(file).replace("\"scope\" : \"IMPORTANT\"", "\"onlySelectedInstrument\" : false, \"countries\" : [ \"DE\" ]")
                .replace("\"scope\" : \"MINE\"", "\"onlySelectedInstrument\" : true"));
        List<PanelConfiguration> former = store.load().perspectives().get(0).panels();
        assertEquals(StoryFilter.Scope.ALL, ((PanelSettings.NewsSettings) former.get(0).settings()).scope());
        assertEquals(StoryFilter.Scope.THIS, ((PanelSettings.NewsSettings) former.get(1).settings()).scope());
    }

    @Test void keepsWhichTopicIsShownAndTurnsTheFormerWindowOfTheSubscriptionsIntoNews(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        var topic = PanelSettings.NewsSettings.following("abo/abo-2/1798600000").with(com.aresstack.aitrader.domain.NewsPeriod.ONE_WEEK);
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(new PanelConfiguration(PanelKind.NEWS, "B", topic, 0, 0)), Map.of())), "p1"));
        assertEquals(topic, store.load().perspectives().get(0).panels().get(0).settings());

        Files.writeString(file, """
                {"schemaVersion":3,"activeId":"market","perspectives":[{"id":"market","name":"Markt","tools":{},
                 "panels":[{"kind":"NEWS_SUBSCRIPTIONS","row":0,"column":0,"bounds":{"x":10,"y":20,"width":600,"height":400}},
                           {"kind":"NEVER_HEARD_OF","row":0,"column":0}],"selections":{}}]}
                """);
        List<PanelConfiguration> former = store.load().perspectives().get(0).panels();
        assertEquals(1, former.size());
        assertEquals(PanelKind.NEWS, former.get(0).kind());
        assertEquals("A", former.get(0).group());
        assertEquals(PanelSettings.NewsSettings.following(""), former.get(0).settings());
        assertEquals(new PanelBounds(10, 20, 600, 400), former.get(0).bounds());
    }

    @Test void roundTripsTimeAndSalesSettings(@TempDir Path directory) throws Exception {
        JsonWorkspaceStore store = new JsonWorkspaceStore(directory.resolve("perspectives.json"));
        PanelSettings.TimeAndSalesSettings settings = new PanelSettings.TimeAndSalesSettings(
                com.aresstack.aitrader.domain.TimeAndSalesWindow.SIXTY_MINUTES, TradeFilter.from(new java.math.BigDecimal("500")));
        PanelSettings.TimeAndSalesSettings large = new PanelSettings.TimeAndSalesSettings(com.aresstack.aitrader.domain.TimeAndSalesWindow.TODAY, TradeFilter.LARGE);
        Path file = directory.resolve("perspectives.json");
        WorkspaceConfiguration market = new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(new PanelConfiguration(PanelKind.TIME_AND_SALES, "A", settings, 0, 0),
                        new PanelConfiguration(PanelKind.TIME_AND_SALES, "B", null, 1, 0),
                        new PanelConfiguration(PanelKind.TIME_AND_SALES, "C", large, 2, 0)), Map.of());
        store.save(new PerspectiveSet(List.of(market), "p1"));
        List<PanelConfiguration> panels = store.load().perspectives().get(0).panels();
        assertEquals(settings, panels.get(0).settings());
        assertEquals(PanelSettings.TimeAndSalesSettings.defaults(), panels.get(1).settings(), "each instance keeps its own settings");
        assertEquals(large, panels.get(2).settings());
        // A file from before there was a choice of large ones.
        Files.writeString(file, Files.readString(file).replaceAll("\\s*,\\s*\"largeOnly\"\\s*:\\s*(true|false)", ""));
        assertEquals(settings, store.load().perspectives().get(0).panels().get(0).settings());
    }

    @Test void restoresTheTabAndTheSpanOfTheCompanyWindow(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        PanelSettings.CompanySettings quarters = new PanelSettings.CompanySettings(CompanyTab.BALANCE, true), years = new PanelSettings.CompanySettings(CompanyTab.ANALYSTS);
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(new PanelConfiguration(PanelKind.COMPANY, null, quarters, 0, 0), new PanelConfiguration(PanelKind.COMPANY, null, years, 1, 0)), Map.of())), "p1"));
        assertEquals(List.of(quarters, years), store.load().perspectives().get(0).panels().stream().map(PanelConfiguration::settings).toList());
        // A file from before there were quarters.
        Files.writeString(file, Files.readString(file).replaceAll("\\s*,\\s*\"quarters\"\\s*:\\s*(true|false)", ""));
        assertEquals(List.of(quarters.withQuarters(false), years), store.load().perspectives().get(0).panels().stream().map(PanelConfiguration::settings).toList());
    }

    @Test void restoresWhichTabsStandInTheCompanyWindowAndInWhatOrder(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        PanelSettings.CompanySettings whole = new PanelSettings.CompanySettings(CompanyTab.PROFILE),
                most = new PanelSettings.CompanySettings(CompanyTab.BALANCE, true, List.of(CompanyTab.FIGURES, CompanyTab.PROFILE, CompanyTab.BALANCE, CompanyTab.DIVIDENDS)),
                ratings = new PanelSettings.CompanySettings(CompanyTab.ANALYSTS, false, List.of(CompanyTab.ANALYSTS));
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(), List.of(new PanelConfiguration(PanelKind.COMPANY, null, whole, 0, 0),
                new PanelConfiguration(PanelKind.COMPANY, null, most, 1, 0), new PanelConfiguration(PanelKind.COMPANY, null, ratings, 2, 0)), Map.of())), "p1"));
        assertEquals(List.of(whole, most, ratings), store.load().perspectives().get(0).panels().stream().map(PanelConfiguration::settings).toList());

        // A tab the file does not know came with a later version and stands where the window would have had it; one that is gone is left out.
        String stored = Files.readString(file);
        Files.writeString(file, stored.replaceAll("\\s*,\\s*\"FORECAST\"|\"FORECAST\"\\s*,\\s*", "").replace("\"FIGURES\", \"PROFILE\"", "\"OWNERS\", \"FIGURES\", \"PROFILE\""));
        assertNotEquals(stored, Files.readString(file));
        assertEquals(List.of(List.of(CompanyTab.values()), List.of(CompanyTab.FIGURES, CompanyTab.PROFILE, CompanyTab.BALANCE, CompanyTab.FORECAST, CompanyTab.DIVIDENDS),
                        List.of(CompanyTab.FORECAST, CompanyTab.ANALYSTS)),
                store.load().perspectives().get(0).panels().stream().map(panel -> ((PanelSettings.CompanySettings) panel.settings()).tabs()).toList());
    }

    @Test void roundTripsWatchlistLayout(@TempDir Path directory) {
        JsonWorkspaceStore store = new JsonWorkspaceStore(directory.resolve("perspectives.json"));
        PanelSettings.WatchlistSettings layout = new PanelSettings.WatchlistSettings("list-1", List.of(
                new PanelSettings.ColumnLayout("last", true, 80), new PanelSettings.ColumnLayout("name", true, 120),
                new PanelSettings.ColumnLayout("isin", true, 110)), "change_percent", false, List.of("DAX"));
        PanelConfiguration watchlist = new PanelConfiguration(PanelKind.WATCHLIST, null, layout, 0, 0, null, false, "LEFT_TOP", true);
        PanelConfiguration legacy = new PanelConfiguration(PanelKind.WATCHLIST, null, PanelSettings.NoSettings.INSTANCE, 1, 0);
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(watchlist, legacy), Map.of())), "p1"));
        List<PanelConfiguration> loaded = store.load().perspectives().get(0).panels();
        assertEquals(layout, loaded.get(0).settings());
        assertEquals(PanelSettings.WatchlistSettings.defaults(), loaded.get(1).settings(), "older files get the default layout");
    }

    @Test void roundTripsWindowGeometryPerPerspective(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        List<PanelSettings.OverlaySpec> indicators = List.of(
                new PanelSettings.OverlaySpec("SMA", Map.of("period", "50.0"), true, "#FF8A3D").withSound("harfe|SMA 200"),
                new PanelSettings.OverlaySpec("MACD", Map.of("fast", "12.0", "slow", "26.0", "signal", "9.0")));
        List<PanelSettings.ComparisonSpec> comparisons = List.of(new PanelSettings.ComparisonSpec("@index", "S&P 500"),
                new PanelSettings.ComparisonSpec("US0000000010", "Demo Chip", "#0F9AA8", true));
        PanelConfiguration placed = new PanelConfiguration(PanelKind.CHART, "A",
                new PanelSettings.ChartSettings(ChartRange.ONE_YEAR, AggregationPeriod.ONE_DAY, ChartStyle.LINE, false,
                        indicators, comparisons).withPatterns(List.of("DOJI")).withPatternFilter("CONFIRMED").withPatternLines(40).withProductPrices(false),
                0, 0, new PanelBounds(12.5, 20, 640, 400), true);
        PanelConfiguration cascaded = new PanelConfiguration(PanelKind.QUOTE, null, null, 1, 0);
        PanelConfiguration analysing = new PanelConfiguration(PanelKind.CHART, "A",
                PanelSettings.ChartSettings.defaults().withAnalysis(true), 2, 0);
        PanelConfiguration side = new PanelConfiguration(PanelKind.NEWS, "A", null, 0, 0, null, false, "RIGHT_BOTTOM", true);
        WorkspaceConfiguration market = new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(placed, cascaded, side, analysing), Map.of());
        WorkspaceConfiguration trading = new WorkspaceConfiguration("p2", "Trading", ToolArrangement.empty(),
                List.of(new PanelConfiguration(PanelKind.CHART, "A", null, 0, 0, new PanelBounds(0, 0, 300, 200), false)),
                Map.of());
        store.save(new PerspectiveSet(List.of(market, trading), "p2"));
        assertTrue(Files.readString(file).contains("\"bounds\""));

        PerspectiveSet loaded = store.load();
        assertEquals("p2", loaded.activeId());
        assertEquals(2, loaded.perspectives().size());
        PanelConfiguration chart = loaded.perspectives().get(0).panels().get(0);
        assertEquals(new PanelBounds(12.5, 20, 640, 400), chart.bounds());
        assertTrue(chart.maximized());
        assertEquals(ChartStyle.LINE, ((PanelSettings.ChartSettings) chart.settings()).style());
        assertEquals(ChartRange.ONE_YEAR, ((PanelSettings.ChartSettings) chart.settings()).range(), "an open chart keeps its own range");
        assertEquals(AggregationPeriod.ONE_DAY, ((PanelSettings.ChartSettings) chart.settings()).period());
        PanelSettings.ChartSettings untouched = (PanelSettings.ChartSettings) loaded.perspectives().get(0).panels().get(3).settings();
        assertEquals(ChartRange.TODAY, untouched.range());
        assertEquals(AggregationPeriod.ONE_MINUTE, untouched.period());
        assertEquals(indicators, ((PanelSettings.ChartSettings) chart.settings()).overlays(), "indicators persist with parameters, hidden flag and colour");
        assertEquals(comparisons, ((PanelSettings.ChartSettings) chart.settings()).comparisons(), "comparisons persist with colour and hidden flag");
        assertEquals(List.of("DOJI"), ((PanelSettings.ChartSettings) chart.settings()).patterns());
        assertEquals("CONFIRMED", ((PanelSettings.ChartSettings) chart.settings()).patternFilter());
        assertEquals(40, ((PanelSettings.ChartSettings) chart.settings()).patternLines());
        assertFalse(((PanelSettings.ChartSettings) chart.settings()).productPrices(), "the share stays where the user changed to it");
        assertTrue(untouched.productPrices(), "nothing stored: the warrant itself");
        assertTrue(((PanelSettings.ChartSettings) chart.settings()).overlays().get(0).hidden());
        assertEquals("", ((PanelSettings.ChartSettings) chart.settings()).overlays().get(1).colour());
        PanelConfiguration news = loaded.perspectives().get(0).panels().get(1);
        assertNull(news.bounds(), "unplaced panels keep cascading");
        assertFalse(news.maximized());
        assertEquals(new PanelBounds(0, 0, 300, 200), loaded.perspectives().get(1).panels().get(0).bounds());
        PanelConfiguration dockedNews = loaded.perspectives().get(0).panels().get(2);
        assertEquals("RIGHT_BOTTOM", dockedNews.placement());
        assertTrue(dockedNews.open());
        assertTrue(news.inCenter());
        PanelConfiguration analysis = loaded.perspectives().get(0).panels().get(3);
        assertTrue(((PanelSettings.ChartSettings) analysis.settings()).analysis(), "the analysis switch is persisted");
        assertFalse(((PanelSettings.ChartSettings) chart.settings()).analysis());
    }

    @Test void roundTripsMinimizedWindowsWithTheirFrame(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        PanelConfiguration parked = new PanelConfiguration(PanelKind.CHART, "A", null, 0, 0,
                new PanelBounds(30, 40, 500, 320), true, null, false, true);
        PanelConfiguration second = new PanelConfiguration(PanelKind.CHART, "B", null, 1, 0,
                new PanelBounds(60, 80, 400, 300), false, null, false, false);
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(),
                List.of(parked, second), Map.of())), "p1"));
        List<PanelConfiguration> loaded = store.load().perspectives().get(0).panels();
        assertTrue(loaded.get(0).minimized());
        assertTrue(loaded.get(0).maximized(), "the maximized state comes back with the restore");
        assertEquals(new PanelBounds(30, 40, 500, 320), loaded.get(0).bounds());
        assertFalse(loaded.get(1).minimized(), "instances of the same kind stay separate");
        assertFalse(new PanelConfiguration(PanelKind.NEWS, "A", null, 0, 0, null, false, "LEFT_TOP", true, true).minimized(),
                "slot panels are never minimized");
    }

    @Test void remembersWhereAWindowStandsBesideTheMainWindow(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        // One on a screen left of the first one, one that has come in again but knows its place, and one that never was outside.
        PanelConfiguration outside = new PanelConfiguration(PanelKind.CHART, "A", null, 0, 0, null, false, null, false, false, null, 0, null, List.of(), null,
                true, new WindowPlacement(-1880, 40.5, 900, 600, true));
        PanelConfiguration back = new PanelConfiguration(PanelKind.QUOTE, "A", null, 1, 0, new PanelBounds(0, 0, 300, 200), false, null, false, false, null, 0, null, List.of(), null,
                false, new WindowPlacement(100, 80, 500, 400, false));
        PanelConfiguration inside = new PanelConfiguration(PanelKind.NEWS, "A", null, 2, 0);
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(), List.of(outside, back, inside), Map.of())), "p1"));

        List<PanelConfiguration> loaded = store.load().perspectives().getFirst().panels();
        assertEquals(List.of(true, false, false), loaded.stream().map(PanelConfiguration::undocked).toList());
        assertEquals(outside.outside(), loaded.get(0).outside());
        assertEquals(back.outside(), loaded.get(1).outside());
        assertNull(loaded.get(2).outside());

        // A place nobody can read costs the place, not the window.
        Files.writeString(file, Files.readString(file).replace("-1880.0", "\"far left\""));
        PanelConfiguration tolerant = store.load().perspectives().getFirst().panels().getFirst();
        assertTrue(tolerant.undocked());
        assertNull(tolerant.outside());
    }

    @Test void restoresWhatTheListsAreNarrowedTo(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        // Three industries of two sectors, and an index nobody knows the countries of.
        MarketScope cars = MarketScope.ALL.withPlace(MarketScope.Place.region("Euro-Raum", List.of("DE", "FR", "IT")))
                .withBranch(new MarketScope.Branch("Autos", null, Set.of("Autohersteller", "Autozulieferer", "Einzelhandel")));
        MarketScope index = MarketScope.ALL.withPlace(MarketScope.Place.index("DEMO00INDEX1", "Demo-Index", List.of()));
        MarketScope chips = MarketScope.ALL.withBranch(MarketScope.Branch.of(Sector.TECHNOLOGY, "Halbleiter"));
        PanelConfiguration alone = new PanelConfiguration(PanelKind.INDICES, PanelConfiguration.PINNED, null, 0, 0, null, false, null, false, false, null, 1, chips);
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(), List.of(alone), Map.of(),
                Map.of("FOKUS", cars, "GELB", index))), "p1"));

        WorkspaceConfiguration loaded = store.load().perspectives().getFirst();
        assertEquals(Map.of("FOKUS", cars, "GELB", index), loaded.scopes());
        assertEquals(chips, loaded.panels().getFirst().scope());

        // What a newer or an older program wrote in another way leaves everything in instead of failing.
        Files.writeString(file, Files.readString(file).replace("\"TECHNOLOGY\"", "\"NEVER_HEARD_OF\"").replace("\"name\" : \"Demo-Index\"", "\"name\" : \"\""));
        WorkspaceConfiguration tolerant = store.load().perspectives().getFirst();
        assertEquals(Map.of("FOKUS", cars), tolerant.scopes());
        assertEquals(Set.of("Halbleiter"), tolerant.panels().getFirst().scope().branch().industries(), "an industry stands for itself, whatever its sector is called");
    }

    /** The link and the security of the tab in front stand with the window, those of the others with the tab. */
    @Test void restoresTheTabsOfAWindow(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        JsonWorkspaceStore store = new JsonWorkspaceStore(file);
        SelectionReference shown = new SelectionReference("DEMO-1", "Demo Industrie AG", "DEMO-1.ETR", "DEMOI", "DEMOA1", true),
                kept = new SelectionReference("DEMO-2", "Demo Bank AG", null);
        List<TabConfiguration> tabs = List.of(new TabConfiguration("1", null, kept), new TabConfiguration("1798600000-3", null, null),
                new TabConfiguration("1798600000-4", "ROT", null), new TabConfiguration("1798600000-5", "FOKUS", kept));
        PanelConfiguration several = new PanelConfiguration(PanelKind.WARRANTS, null, null, 0, 0, null, false, null, false, false, shown, 1, null, tabs, "1798600000-3");
        PanelConfiguration one = new PanelConfiguration(PanelKind.CERTIFICATES, "FOKUS", null, 0, 0, null, false, null, false, false, null, 2, null,
                List.of(new TabConfiguration("1", null, null)), "1");
        store.save(new PerspectiveSet(List.of(new WorkspaceConfiguration("p1", "Markt", ToolArrangement.empty(), List.of(several, one), Map.of())), "p1"));
        assertEquals(List.of(several, one), store.load().perspectives().get(0).panels());

        // Written by hand: without an id, twice the same one, and none in front.
        Files.writeString(file, Files.readString(file).replace("\"front\" : true", "\"front\" : false").replace("\"1798600000-4\"", "\"1\"").replace("\"1798600000-5\"", "\" \""));
        PanelConfiguration repaired = store.load().perspectives().get(0).panels().get(0);
        assertEquals(tabs.subList(0, 2), repaired.tabs());
        assertNull(repaired.tab(), "the program then takes the first one");

        // From before there were tabs.
        Files.writeString(file, Files.readString(file).replace("\"tabs\"", "\"unknown\""));
        assertEquals(List.of(), store.load().perspectives().get(0).panels().get(0).tabs());
    }

    @Test void migratesSchemaTwoToolIdsIntoPlacedPanels(@TempDir Path directory) throws Exception {
        Path file = directory.resolve("perspectives.json");
        Files.writeString(file, """
                {"schemaVersion":2,"activeId":"market","perspectives":[{"id":"market","name":"Markt",
                 "tools":{"order":{"LEFT_TOP":["watchlist","search"],"RIGHT_BOTTOM":["news"]},
                          "open":{"LEFT_TOP":"search"},"widths":{"LEFT":280.0},"topShares":{}},
                 "panels":[{"kind":"CHART","group":"A","row":0,"column":0,"settings":{}}],"selections":{}}]}
                """);
        PerspectiveSet loaded = new JsonWorkspaceStore(file).load();
        List<PanelConfiguration> panels = loaded.perspectives().get(0).panels();
        assertEquals(4, panels.size(), "chart plus three former tools");
        PanelConfiguration search = panels.stream().filter(panel -> panel.kind() == PanelKind.SEARCH).findFirst().orElseThrow();
        assertEquals("LEFT_TOP", search.placement());
        assertTrue(search.open());
        PanelConfiguration watchlist = panels.stream().filter(panel -> panel.kind() == PanelKind.WATCHLIST).findFirst().orElseThrow();
        assertFalse(watchlist.open());
        assertEquals("A", panels.stream().filter(panel -> panel.kind() == PanelKind.NEWS).findFirst().orElseThrow().group());
        assertEquals(280.0, loaded.perspectives().get(0).tools().width("LEFT", 0));
    }
}
