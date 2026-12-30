package demo.ui.fx.research;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.MarketScope;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.toolwindow.Icons;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.collections.FXCollections;
import javafx.collections.MapChangeListener;
import javafx.collections.ObservableMap;
import javafx.geometry.Insets;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TitledPane;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Builds the research windows from what the features registered in {@link ResearchViews}. The
 * panel factory and the icon lookup of the shell call in here; a kind without a registered
 * panel shows a hint instead, so a missing feature never breaks the workspace.
 */
public final class ResearchPanels {
    private ResearchPanels() {
    }

    public static boolean handles(PanelKind kind) {
        return switch (kind) {
            case SCREENER, SECTORS, MARKET_MAP, EVENT_CALENDAR, ETF_SCREENER, INSIDER_TRADES, QUOTE_SOURCES,
                 STOCK_BRIEFING, COMPANY, INSIGHT -> true;
            default -> slot(kind);
        };
    }

    /** Windows that have their place in the program before their feature is built. */
    private static boolean slot(PanelKind kind) {
        return switch (kind) {
            case TODAY, ALERTS, PULLBACKS, IDEAS, JOURNAL, HIT_RATES, LAB, SCHOOL, DATA_SOURCES, VOLATILITY -> true;
            default -> false;
        };
    }

    /**
     * Whether the program offers this window: a slot only once its feature has registered a view, so
     * that menu, shortcuts and advisors never lead to an empty window.
     */
    public static boolean offered(DesktopContext context, PanelKind kind) {
        return !slot(kind) || views(context).panel(kind).isPresent();
    }

    public static String icon(PanelKind kind) {
        return switch (kind) {
            // Not the magnifier: that one is the search, and both can stand in the same rail.
            case SCREENER, ETF_SCREENER -> Icons.FILTER;
            case SECTORS -> Icons.LAYERS;
            case MARKET_MAP -> Icons.INDEX;
            case EVENT_CALENDAR -> Icons.CLOCK;
            case INSIDER_TRADES -> Icons.ANALYST;
            case QUOTE_SOURCES -> Icons.EXCHANGE;
            case STOCK_BRIEFING -> Icons.BUILDING;
            case INSIGHT -> Icons.INDICATORS;
            case ALERTS -> Icons.BELL;
            case VOLATILITY -> Icons.VOLATILITY;
            case TODAY -> Icons.HOME;
            case PULLBACKS -> Icons.PULLBACK;
            case IDEAS -> Icons.BULB;
            case JOURNAL -> Icons.BOOK;
            case HIT_RATES -> Icons.TARGET;
            case LAB -> Icons.FLASK;
            case SCHOOL -> Icons.SCHOOL;
            case DATA_SOURCES -> Icons.PLUG;
            default -> Icons.LIST;
        };
    }

    /** The panel of a research kind. */
    public static WorkspacePanel create(PanelState state, DesktopContext context, FxWorkspace workspace) {
        ResearchViews views = views(context);
        if (state.kind() == PanelKind.STOCK_BRIEFING && views.panel(PanelKind.STOCK_BRIEFING).isEmpty()) {
            return new Briefing(views, context, workspace);
        }
        return views.panel(state.kind())
                .map(builder -> builder.create(state, context, workspace))
                .orElseGet(() -> placeholder(state.kind().label(), state.kind().label() + " ist noch nicht angebunden."));
    }

    /**
     * The market overview with the research tabs next to the given index view. Without any
     * registered tab the index view is returned unchanged.
     */
    public static WorkspacePanel overview(WorkspacePanel indices, PanelState state, DesktopContext context,
                                          FxWorkspace workspace) {
        ResearchViews views = views(context);
        List<PanelKind> tabs = views.overviewTabs();
        return tabs.isEmpty() ? indices : new Overview(indices, tabs, views, state, context, workspace);
    }

    static ResearchViews views(DesktopContext context) {
        return context.research().find(ResearchViews.class).orElseGet(ResearchViews::new);
    }

    /**
     * Index view plus one lazily built tab per registered overview kind. All of them are one window: what the user
     * narrows in one tab, a country or a line of business, the others are narrowed to as well.
     */
    private static final class Overview implements WorkspacePanel {
        private final WorkspacePanel indices;
        private final List<PanelKind> kinds;
        private final TabPane tabs = new TabPane();
        private final Map<PanelKind, WorkspacePanel> built = new EnumMap<>(PanelKind.class);
        /** What the chosen tab cannot be narrowed to. */
        private final ObservableMap<MarketScope.Part, String> gaps = FXCollections.observableMap(new EnumMap<>(MarketScope.Part.class));
        private final MapChangeListener<MarketScope.Part, String> gapsChanged = change -> gaps();
        private Selection selection;
        private MarketScope scope = MarketScope.ALL;

        Overview(WorkspacePanel indices, List<PanelKind> kinds, ResearchViews views, PanelState state,
                 DesktopContext context, FxWorkspace workspace) {
            this.indices = indices;
            this.kinds = List.copyOf(kinds);
            tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            tabs.getStyleClass().add("research-overview");
            Tab first = new Tab("Indizes", indices.node());
            first.setId("overview-indices");
            tabs.getTabs().add(first);
            for (PanelKind kind : kinds) {
                Tab tab = new Tab(kind.label());
                tab.setId("overview-" + kind.id());
                tab.selectedProperty().addListener((property, was, selected) -> {
                    if (!selected || built.containsKey(kind)) return;
                    PanelState own = new PanelState(state.panelId() + ":" + kind.id(), kind, state.group(), null, 0, 0, false);
                    WorkspacePanel panel;
                    try {
                        panel = views.panel(kind).orElseThrow().create(own, context, workspace);
                    } catch (RuntimeException failure) {
                        panel = placeholder(kind.label(), kind.label() + " konnte nicht geöffnet werden: " + failure.getMessage());
                    }
                    built.put(kind, panel);
                    tab.setContent(panel.node());
                    watch(panel);
                    if (selection != null) panel.selectionChanged(selection);
                    if (!kind.narrowedBy().isEmpty()) panel.scopeChanged(scope.only(kind.narrowedBy()));
                    gaps();
                });
                tabs.getTabs().add(tab);
            }
            watch(indices);
            tabs.getSelectionModel().selectedIndexProperty().addListener(observable -> gaps());
            gaps();
        }

        private void watch(WorkspacePanel panel) {
            if (panel.outOfScope() != null) panel.outOfScope().addListener(gapsChanged);
        }

        /** The kind of window the chosen tab is, and the panel in it; null while it has none. */
        private PanelKind chosenKind() {
            int chosen = tabs.getSelectionModel().getSelectedIndex() - 1;
            return chosen < 0 ? PanelKind.INDICES : kinds.get(chosen);
        }

        private WorkspacePanel chosen() {
            PanelKind kind = chosenKind();
            return kind == PanelKind.INDICES ? indices : built.get(kind);
        }

        /** The title names what the chosen tab goes by, and nothing it does not know. */
        private void gaps() {
            Map<MarketScope.Part, String> now = new EnumMap<>(MarketScope.Part.class);
            WorkspacePanel panel = chosen();
            if (panel != null && panel.outOfScope() != null) now.putAll(panel.outOfScope());
            for (MarketScope.Part part : MarketScope.Part.values()) if (!chosenKind().narrowedBy().contains(part)) now.put(part, "");
            gaps.keySet().retainAll(now.keySet());
            gaps.putAll(now);
        }

        @Override public Node node() { return tabs; }
        @Override public ObservableValue<String> title() { return indices.title(); }
        @Override public List<MenuItem> options() { return indices.options(); }
        @Override public List<Node> headerControls() { return indices.headerControls(); }
        @Override public boolean needsInstrument() { return false; }

        /** What the chosen tab paints, e.g. the market map: an advisor names and frames it here as in its own window. */
        @Override public Presentable presentable() {
            WorkspacePanel panel = chosen();
            return panel == null ? null : panel.presentable();
        }

        @Override public void refresh() {
            indices.refresh();
            built.values().forEach(WorkspacePanel::refresh);
        }

        @Override public void apply(PanelState state) {
            indices.apply(state);
        }

        @Override public void selectionChanged(Selection selection) {
            this.selection = selection;
            indices.selectionChanged(selection);
            built.values().forEach(panel -> panel.selectionChanged(selection));
        }

        @Override public void scopeChanged(MarketScope scope) {
            this.scope = scope;
            indices.scopeChanged(scope);
            built.forEach((kind, panel) -> {
                if (!kind.narrowedBy().isEmpty()) panel.scopeChanged(scope.only(kind.narrowedBy()));
            });
        }

        @Override public ObservableMap<MarketScope.Part, String> outOfScope() {
            return gaps;
        }

        @Override public void close() {
            indices.close();
            built.values().forEach(WorkspacePanel::close);
        }
    }

    /** The registered sections stacked for one stock. */
    private static final class Briefing implements WorkspacePanel {
        private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.STOCK_BRIEFING.label());
        private final List<ResearchViews.Section> sections = new ArrayList<>();
        private final ScrollPane scroll = new ScrollPane();

        Briefing(ResearchViews views, DesktopContext context, FxWorkspace workspace) {
            VBox box = new VBox(6);
            box.setPadding(new Insets(8));
            box.getStyleClass().add("stock-briefing");
            for (ResearchViews.SectionEntry entry : views.sections()) {
                try {
                    ResearchViews.Section section = entry.builder().create(context, workspace);
                    sections.add(section);
                    TitledPane pane = new TitledPane(entry.title(), section.node());
                    pane.setId("briefing-" + entry.id());
                    box.getChildren().add(pane);
                } catch (RuntimeException failure) {
                    box.getChildren().add(hint(entry.title() + " ist nicht verfügbar: " + failure.getMessage()));
                }
            }
            if (box.getChildren().isEmpty()) box.getChildren().add(hint("Für den Aktienüberblick ist noch nichts angebunden."));
            scroll.setFitToWidth(true);
            scroll.setContent(box);
        }

        @Override public Node node() { return scroll; }
        @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
        @Override public void apply(PanelState state) { }

        @Override public void selectionChanged(Selection selection) {
            title.set(selection == null ? PanelKind.STOCK_BRIEFING.label()
                    : PanelKind.STOCK_BRIEFING.label() + " · " + selection.instrument().name());
            sections.forEach(section -> section.show(selection));
        }

        @Override public void close() {
            sections.forEach(ResearchViews.Section::close);
        }
    }

    private static Label hint(String message) {
        Label label = new Label(message);
        label.getStyleClass().add("placeholder");
        label.setWrapText(true);
        label.setPadding(new Insets(12));
        return label;
    }

    private static WorkspacePanel placeholder(String name, String message) {
        ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(name);
        Label label = hint(message);
        return new WorkspacePanel() {
            @Override public Node node() { return label; }
            @Override public ObservableValue<String> title() { return title.getReadOnlyProperty(); }
            @Override public boolean needsInstrument() { return false; }
            @Override public void apply(PanelState state) { }
            @Override public void selectionChanged(Selection selection) { }
            @Override public void close() { }
        };
    }
}
