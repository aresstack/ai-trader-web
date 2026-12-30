package demo.ui.fx.workspace;

import com.aresstack.aitrader.application.port.WorkspaceStore;
import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.news.story.StoryRegion;
import com.aresstack.aitrader.application.timesales.TradeFilter;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PerspectiveSet;
import com.aresstack.aitrader.application.workspace.ToolArrangement;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.SelectionReference;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.TabConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Versioned JSON file with all perspectives; unknown fields are ignored, unknown enums skipped. */
public final class JsonWorkspaceStore implements WorkspaceStore {
    private final Path file;
    private final ObjectMapper json = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);

    public JsonWorkspaceStore(Path file) {
        this.file = file;
    }

    @Override public synchronized PerspectiveSet load() {
        if (!Files.exists(file)) return PerspectiveSet.empty();
        try {
            JsonNode root = json.readTree(Files.readString(file));
            int version = root.path("schemaVersion").asInt(0);
            if (version > WorkspaceConfiguration.SCHEMA_VERSION) {
                throw new IllegalStateException("Perspektiven-Datei stammt aus einer neueren Version.");
            }
            // Schema 1 stored fixed sidebars; its layouts no longer apply, start from the templates.
            if (version < 2) return PerspectiveSet.empty();
            List<WorkspaceConfiguration> result = new ArrayList<>();
            for (JsonNode node : root.path("perspectives")) {
                WorkspaceConfiguration configuration = readPerspective(node);
                if (configuration != null) result.add(configuration);
            }
            // Files from before the templates were counted have no such list; the set then knows what they had.
            List<String> introduced = null;
            if (root.path("introduced").isArray()) {
                introduced = new ArrayList<>();
                for (JsonNode template : root.path("introduced")) if (template.isTextual()) introduced.add(template.asText());
            }
            return new PerspectiveSet(result, root.path("activeId").asText(null), introduced);
        } catch (IOException failure) {
            throw new IllegalStateException("Perspektiven konnten nicht geladen werden.", failure);
        }
    }

    @Override public synchronized void save(PerspectiveSet set) {
        ObjectNode root = json.createObjectNode();
        root.put("schemaVersion", WorkspaceConfiguration.SCHEMA_VERSION);
        if (set.activeId() != null) root.put("activeId", set.activeId());
        ArrayNode introduced = root.putArray("introduced");
        for (String template : set.introduced()) introduced.add(template);
        ArrayNode perspectives = root.putArray("perspectives");
        for (WorkspaceConfiguration configuration : set.perspectives()) perspectives.add(writePerspective(configuration));
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            Files.writeString(temporary, json.writeValueAsString(root));
            AtomicFiles.replace(temporary, file);
        } catch (IOException failure) {
            throw new IllegalStateException("Perspektiven konnten nicht gespeichert werden.", failure);
        }
    }

    private WorkspaceConfiguration readPerspective(JsonNode node) {
        if (!node.path("id").isTextual()) return null;
        List<PanelConfiguration> panels = new ArrayList<>();
        for (JsonNode panel : node.path("panels")) {
            // The subscriptions had a window of their own; now they are in the drop-down of the news window.
            boolean topics = panel.path("kind").asText("").equals("NEWS_SUBSCRIPTIONS");
            PanelKind kind = topics ? PanelKind.NEWS : enumValue(PanelKind.class, panel.path("kind").asText(""));
            if (kind == null) continue;
            JsonNode bounds = panel.path("bounds");
            com.aresstack.aitrader.application.workspace.PanelBounds placed = bounds.isObject() && bounds.path("width").asDouble(0) > 0
                    ? new com.aresstack.aitrader.application.workspace.PanelBounds(bounds.path("x").asDouble(0), bounds.path("y").asDouble(0),
                            bounds.path("width").asDouble(0), bounds.path("height").asDouble(0),
                            bounds.path("areaWidth").asDouble(0), bounds.path("areaHeight").asDouble(0)) : null;
            String placement = panel.path("placement").asText(null);
            if (placement != null && !ToolArrangement.SLOTS.contains(placement)) placement = null;
            panels.add(new PanelConfiguration(kind, topics ? WorkspaceState.DEFAULT_GROUP : panel.path("group").asText(null),
                    topics ? PanelSettings.NewsSettings.following("") : readSettings(kind, panel.path("settings")), panel.path("row").asInt(0), panel.path("column").asInt(0),
                    placed, panel.path("maximized").asBoolean(false), placement, panel.path("open").asBoolean(false),
                    panel.path("minimized").asBoolean(false), readReference(panel.path("selection")), panel.path("layer").asInt(0),
                    readScope(panel.path("scope")), readTabs(panel.path("tabs")), frontTab(panel.path("tabs"))));
        }
        // Schema 2 kept side tools as ids in the arrangement; they are panels with a placement now.
        JsonNode legacyOrder = node.path("tools").path("order");
        if (legacyOrder.isObject()) {
            JsonNode legacyOpen = node.path("tools").path("open");
            for (String slot : ToolArrangement.SLOTS) {
                for (JsonNode id : legacyOrder.path(slot)) {
                    PanelKind kind = PanelKind.parse(id.asText("")).orElse(null);
                    if (kind == null || panels.stream().anyMatch(panel -> panel.kind() == kind)) continue;
                    String group = kind == PanelKind.NEWS || kind == PanelKind.ORDER ? WorkspaceState.DEFAULT_GROUP : null;
                    panels.add(new PanelConfiguration(kind, group, null, 0, 0, null, false, slot,
                            id.asText().equals(legacyOpen.path(slot).asText(null))));
                }
            }
        }
        Map<String, SelectionReference> selections = new LinkedHashMap<>();
        node.path("selections").fields().forEachRemaining(entry -> {
            SelectionReference reference = readReference(entry.getValue());
            if (reference != null) selections.put(entry.getKey(), reference);
        });
        Map<String, MarketScope> scopes = new LinkedHashMap<>();
        node.path("scopes").fields().forEachRemaining(entry -> {
            MarketScope scope = readScope(entry.getValue());
            if (!scope.everything()) scopes.put(entry.getKey(), scope);
        });
        return new WorkspaceConfiguration(node.path("id").asText(), node.path("name").asText(null),
                readTools(node.path("tools")), panels, selections, scopes);
    }

    /** The tabs of a window from left to right; none in a file from before there were some. */
    private static List<TabConfiguration> readTabs(JsonNode node) {
        Map<String, TabConfiguration> tabs = new LinkedHashMap<>();
        for (JsonNode tab : node) {
            String id = tab.path("id").asText("");
            if (!id.isBlank()) tabs.putIfAbsent(id, new TabConfiguration(id, tab.path("group").asText(null), readReference(tab.path("selection"))));
        }
        return List.copyOf(tabs.values());
    }

    private static String frontTab(JsonNode node) {
        for (JsonNode tab : node) if (tab.path("front").asBoolean(false)) return tab.path("id").asText(null);
        return null;
    }

    private static MarketScope readScope(JsonNode node) {
        JsonNode place = node.path("place"), branch = node.path("branch");
        Sector sector = enumValue(Sector.class, branch.path("sector").asText(""));
        java.util.Set<String> industries = readStrings(branch.path("industries"));
        return new MarketScope(place.path("name").asText("").isBlank() ? null
                : new MarketScope.Place(place.path("name").asText(), readStrings(place.path("countries")), place.path("index").asText("")),
                branch.path("name").asText("").isBlank() || sector == null && industries.isEmpty() ? null
                : new MarketScope.Branch(branch.path("name").asText(), sector, industries));
    }

    private static void writeScope(ObjectNode written, MarketScope scope) {
        if (scope.place() != null) {
            ObjectNode place = written.putObject("place").put("name", scope.place().name());
            writeStrings(place.putArray("countries"), scope.place().countries());
            if (scope.place().isIndex()) place.put("index", scope.place().index());
        }
        if (scope.branch() != null) {
            ObjectNode branch = written.putObject("branch").put("name", scope.branch().name());
            if (scope.branch().sector() != null) branch.put("sector", scope.branch().sector().name());
            if (!scope.branch().industries().isEmpty()) writeStrings(branch.putArray("industries"), scope.branch().industries());
        }
    }

    private static SelectionReference readReference(JsonNode value) {
        if (!value.path("instrumentId").isTextual() || value.path("instrumentId").asText().isBlank()) return null;
        return new SelectionReference(value.path("instrumentId").asText(),
                value.path("instrumentName").asText(null), value.path("listingId").asText(null),
                value.path("symbol").asText(""), value.path("wkn").asText(""), value.path("venueChosen").asBoolean(false));
    }

    private static void writeReference(ObjectNode written, SelectionReference reference) {
        written.put("instrumentId", reference.instrumentId()).put("instrumentName", reference.instrumentName());
        if (reference.listingId() != null) written.put("listingId", reference.listingId());
        if (!reference.symbol().isEmpty()) written.put("symbol", reference.symbol());
        if (!reference.wkn().isEmpty()) written.put("wkn", reference.wkn());
        if (reference.venueChosen()) written.put("venueChosen", true);
    }

    private static ToolArrangement readTools(JsonNode node) {
        Map<String, List<String>> order = new LinkedHashMap<>();
        node.path("order").fields().forEachRemaining(entry -> {
            List<String> ids = new ArrayList<>();
            for (JsonNode id : entry.getValue()) if (id.isTextual()) ids.add(id.asText());
            order.put(entry.getKey(), ids);
        });
        Map<String, String> open = new LinkedHashMap<>();
        node.path("open").fields().forEachRemaining(entry -> open.put(entry.getKey(), entry.getValue().asText()));
        Map<String, Double> widths = new LinkedHashMap<>();
        node.path("widths").fields().forEachRemaining(entry -> widths.put(entry.getKey(), entry.getValue().asDouble()));
        Map<String, Double> shares = new LinkedHashMap<>();
        node.path("topShares").fields().forEachRemaining(entry -> shares.put(entry.getKey(), entry.getValue().asDouble()));
        return new ToolArrangement(order, open, widths, shares);
    }

    private PanelSettings readSettings(PanelKind kind, JsonNode node) {
        if (node.isMissingNode() || node.isNull()) return null;
        return switch (kind) {
            // An open chart keeps its own range and period, so that a small one can show the month beside a big
            // one of today; only a new chart starts with today in one-minute candles.
            case CHART -> new PanelSettings.ChartSettings(enumValue(ChartRange.class, node.path("range").asText("")),
                    enumValue(AggregationPeriod.class, node.path("period").asText("")),
                    enumValue(ChartStyle.class, node.path("style").asText("")),
                    node.path("showVolume").asBoolean(true), readOverlays(node.path("indicators")), readComparisons(node.path("comparisons")),
                    node.path("analysis").asBoolean(false), node.path("contributions").asBoolean(false),
                    node.has("patterns") ? List.copyOf(readStrings(node.path("patterns"))) : null,
                    node.path("patternsHidden").asBoolean(false),
                    node.has("patternFilter") ? node.path("patternFilter").asText() : null,
                    node.path("patternLines").asInt(0), node.path("productPrices").asBoolean(false));
            case NEWS -> new PanelSettings.NewsSettings(newsScope(node), node.path("followed").asText(""), enumValue(NewsPeriod.class, node.path("period").asText("")),
                    readStrings(node.path("sources")), readStrings(node.path("themes")), readRegions(node.path("regions")));
            case TIME_AND_SALES -> new PanelSettings.TimeAndSalesSettings(
                    enumValue(com.aresstack.aitrader.domain.TimeAndSalesWindow.class, node.path("window").asText("")),
                    new TradeFilter(decimal(node.path("minimumSize")), node.path("largeOnly").asBoolean(false)));
            case WATCHLIST -> readWatchlistSettings(node);
            // A window from before the tabs stands on the one its kind leads to.
            case COMPANY, ANALYSTS, FUNDAMENTAL_CHART -> node.has("tab")
                    ? new PanelSettings.CompanySettings(enumValue(CompanyTab.class, node.path("tab").asText("")), node.path("quarters").asBoolean(false)) : PanelSettings.defaultsFor(kind);
            default -> PanelSettings.NoSettings.INSTANCE;
        };
    }

    private static PanelSettings.WatchlistSettings readWatchlistSettings(JsonNode node) {
        // A stored layout always names its columns; without them it is from before there was one.
        if (!node.path("columns").isArray()) return PanelSettings.WatchlistSettings.defaults().withWatchlist(node.path("watchlistId").asText(null));
        List<PanelSettings.ColumnLayout> columns = new ArrayList<>();
        for (JsonNode column : node.path("columns")) {
            if (!column.path("id").isTextual()) continue;
            columns.add(new PanelSettings.ColumnLayout(column.path("id").asText(),
                    column.path("visible").asBoolean(false), column.path("width").asDouble(0)));
        }
        List<String> collapsed = new ArrayList<>();
        for (JsonNode group : node.path("collapsedGroups")) if (group.isTextual()) collapsed.add(group.asText());
        return new PanelSettings.WatchlistSettings(node.path("watchlistId").asText(null), columns,
                node.path("sortColumn").asText(null), node.path("sortAscending").asBoolean(true), collapsed,
                PanelSettings.WatchlistSettings.View.parse(node.path("view").asText("")),
                PanelSettings.WatchlistSettings.Line.parse(node.path("line").asText("")));
    }

    private ObjectNode writePerspective(WorkspaceConfiguration configuration) {
        ObjectNode node = json.createObjectNode();
        node.put("id", configuration.id()).put("name", configuration.name());
        ObjectNode tools = node.putObject("tools");
        ObjectNode widths = tools.putObject("widths");
        configuration.tools().widths().forEach(widths::put);
        ObjectNode shares = tools.putObject("topShares");
        configuration.tools().topShares().forEach(shares::put);
        ArrayNode panels = node.putArray("panels");
        for (PanelConfiguration panel : configuration.panels()) {
            ObjectNode written = panels.addObject().put("kind", panel.kind().name())
                    .put("row", panel.row()).put("column", panel.column());
            if (panel.group() != null) written.put("group", panel.group());
            if (panel.placement() != null) written.put("placement", panel.placement());
            if (panel.open()) written.put("open", true);
            if (panel.bounds() != null) {
                var bounds = written.putObject("bounds").put("x", panel.bounds().x()).put("y", panel.bounds().y())
                        .put("width", panel.bounds().width()).put("height", panel.bounds().height());
                if (panel.bounds().measured()) bounds.put("areaWidth", panel.bounds().areaWidth()).put("areaHeight", panel.bounds().areaHeight());
            }
            if (panel.maximized()) written.put("maximized", true);
            if (panel.minimized()) written.put("minimized", true);
            if (panel.layer() > 0) written.put("layer", panel.layer());
            if (panel.selection() != null) writeReference(written.putObject("selection"), panel.selection());
            if (panel.scope() != null) writeScope(written.putObject("scope"), panel.scope());
            if (!panel.tabs().isEmpty()) writeTabs(written.putArray("tabs"), panel);
            writeSettings(written.putObject("settings"), panel.settings());
        }
        ObjectNode selections = node.putObject("selections");
        configuration.selections().forEach((group, reference) -> writeReference(selections.putObject(group), reference));
        if (!configuration.scopes().isEmpty()) {
            ObjectNode scopes = node.putObject("scopes");
            configuration.scopes().forEach((group, scope) -> writeScope(scopes.putObject(group), scope));
        }
        return node;
    }

    /** The link and the security of the tab in front are those of the window and stand there. */
    private static void writeTabs(ArrayNode written, PanelConfiguration panel) {
        for (TabConfiguration tab : panel.tabs()) {
            ObjectNode node = written.addObject().put("id", tab.id());
            if (tab.id().equals(panel.tab())) node.put("front", true);
            if (tab.group() != null) node.put("group", tab.group());
            if (tab.selection() != null) writeReference(node.putObject("selection"), tab.selection());
        }
    }

    private static List<PanelSettings.OverlaySpec> readOverlays(JsonNode node) {
        List<PanelSettings.OverlaySpec> overlays = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.path("type").isTextual()) continue;
            Map<String, String> parameters = new LinkedHashMap<>();
            item.path("parameters").fields().forEachRemaining(entry -> parameters.put(entry.getKey(), entry.getValue().asText()));
            overlays.add(new PanelSettings.OverlaySpec(item.path("type").asText(), parameters, item.path("hidden").asBoolean(false),
                    item.path("colour").asText(""), item.path("sound").asText("")));
        }
        return overlays;
    }

    private static List<PanelSettings.ComparisonSpec> readComparisons(JsonNode node) {
        List<PanelSettings.ComparisonSpec> comparisons = new ArrayList<>();
        for (JsonNode item : node) {
            if (item.path("subject").asText("").isBlank()) continue;
            comparisons.add(new PanelSettings.ComparisonSpec(item.path("subject").asText(), item.path("label").asText(""),
                    item.path("colour").asText(""), item.path("hidden").asBoolean(false)));
        }
        return comparisons;
    }

    private static void writeSettings(ObjectNode node, PanelSettings settings) {
        switch (settings) {
            case PanelSettings.ChartSettings chart -> {
                node.put("range", chart.range().name())
                        .put("period", chart.period().name()).put("style", chart.style().name())
                        .put("showVolume", chart.showVolume());
                if (chart.analysis()) node.put("analysis", true);
                if (chart.contributions()) node.put("contributions", true);
                if (chart.productPrices()) node.put("productPrices", true);
                if (chart.patternsHidden()) node.put("patternsHidden", true);
                if (chart.patternFilter() != null) node.put("patternFilter", chart.patternFilter());
                if (chart.patternLines() > 0) node.put("patternLines", chart.patternLines());
                if (chart.patterns() != null) {
                    ArrayNode patterns = node.putArray("patterns");
                    chart.patterns().forEach(patterns::add);
                }
                if (!chart.overlays().isEmpty()) {
                    ArrayNode indicators = node.putArray("indicators");
                    for (PanelSettings.OverlaySpec overlay : chart.overlays()) {
                        ObjectNode written = indicators.addObject().put("type", overlay.type());
                        if (overlay.hidden()) written.put("hidden", true);
                        if (!overlay.colour().isEmpty()) written.put("colour", overlay.colour());
                        if (!overlay.sound().isEmpty()) written.put("sound", overlay.sound());
                        ObjectNode parameters = written.putObject("parameters");
                        overlay.parameters().forEach(parameters::put);
                    }
                }
                if (!chart.comparisons().isEmpty()) {
                    ArrayNode comparisons = node.putArray("comparisons");
                    for (PanelSettings.ComparisonSpec comparison : chart.comparisons()) {
                        ObjectNode written = comparisons.addObject().put("subject", comparison.subject());
                        if (!comparison.label().isEmpty()) written.put("label", comparison.label());
                        if (!comparison.colour().isEmpty()) written.put("colour", comparison.colour());
                        if (comparison.hidden()) written.put("hidden", true);
                    }
                }
            }
            case PanelSettings.NewsSettings news -> {
                node.put("scope", news.scope().name()).put("period", news.period().name());
                if (!news.followed().isEmpty()) node.put("followed", news.followed());
                if (!news.sources().isEmpty()) writeStrings(node.putArray("sources"), news.sources());
                if (!news.themes().isEmpty()) writeStrings(node.putArray("themes"), news.themes());
                if (!news.regions().isEmpty()) {
                    writeStrings(node.putArray("regions"), news.regions().stream().map(Enum::name).collect(java.util.stream.Collectors.toSet()));
                }
            }
            case PanelSettings.TimeAndSalesSettings timeAndSales -> node.put("window", timeAndSales.window().name())
                    .put("minimumSize", timeAndSales.filter().minimum().toPlainString()).put("largeOnly", timeAndSales.filter().largeOnly());
            case PanelSettings.WatchlistSettings watchlist -> {
                if (watchlist.watchlistId() != null) node.put("watchlistId", watchlist.watchlistId());
                ArrayNode columns = node.putArray("columns");
                for (PanelSettings.ColumnLayout column : watchlist.columns()) {
                    columns.addObject().put("id", column.id()).put("visible", column.visible()).put("width", column.width());
                }
                if (watchlist.sortColumn() != null) {
                    node.put("sortColumn", watchlist.sortColumn()).put("sortAscending", watchlist.sortAscending());
                }
                if (!watchlist.collapsedGroups().isEmpty()) {
                    ArrayNode collapsed = node.putArray("collapsedGroups");
                    watchlist.collapsedGroups().forEach(collapsed::add);
                }
                node.put("view", watchlist.view().id()).put("line", watchlist.line().id());
            }
            case PanelSettings.CompanySettings company -> node.put("tab", company.tab().name()).put("quarters", company.quarters());
            case PanelSettings.NoSettings ignored -> { }
        }
    }

    /** Textual entries only; an empty string is a valid value ("without metadata"). */
    private static java.util.Set<String> readStrings(JsonNode node) {
        java.util.Set<String> values = new java.util.LinkedHashSet<>();
        for (JsonNode item : node) if (item.isTextual()) values.add(item.asText());
        return values;
    }

    /** Files from before the choice of a scope only know whether the window kept to its security. */
    private static StoryFilter.Scope newsScope(JsonNode node) {
        StoryFilter.Scope scope = enumValue(StoryFilter.Scope.class, node.path("scope").asText(""));
        if (scope != null) return scope;
        return node.path("onlySelectedInstrument").asBoolean(true) ? StoryFilter.Scope.THIS : StoryFilter.Scope.ALL;
    }

    private static java.util.Set<StoryRegion> readRegions(JsonNode node) {
        java.util.Set<StoryRegion> regions = java.util.EnumSet.noneOf(StoryRegion.class);
        for (String name : readStrings(node)) {
            StoryRegion region = enumValue(StoryRegion.class, name);
            if (region != null) regions.add(region);
        }
        return regions;
    }

    private static void writeStrings(ArrayNode node, java.util.Set<String> values) {
        values.stream().sorted().forEach(node::add);
    }

    private static java.math.BigDecimal decimal(JsonNode node) {
        try {
            return node.isNumber() ? node.decimalValue()
                    : node.isTextual() && !node.asText().isBlank() ? new java.math.BigDecimal(node.asText().trim()) : null;
        } catch (NumberFormatException invalid) {
            return null;
        }
    }

    private static <E extends Enum<E>> E enumValue(Class<E> type, String name) {
        try {
            return name.isBlank() ? null : Enum.valueOf(type, name);
        } catch (IllegalArgumentException unknown) {
            return null;
        }
    }
}
