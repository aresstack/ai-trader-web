package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Built-in perspective templates. They are starting points the user may change, duplicate or
 * close; nothing in the application depends on a particular template existing.
 */
public final class PerspectiveTemplates {
    public static final String WATCHLIST = "watchlist";
    public static final String SEARCH = "search";
    public static final String PORTFOLIO = "portfolio";
    public static final String ORDER = "order";
    public static final String NEWS = "news";
    public static final String ASSISTANT = "assistant";

    private PerspectiveTemplates() {
    }

    /** Default tool placement shared by all templates; only the open tools differ. */
    public static ToolArrangement defaultTools(List<String> openTools) {
        Map<String, List<String>> order = new LinkedHashMap<>();
        order.put("LEFT_TOP", List.of(WATCHLIST, SEARCH));
        order.put("LEFT_BOTTOM", List.of(PORTFOLIO));
        order.put("RIGHT_TOP", List.of(ASSISTANT, ORDER));
        order.put("RIGHT_BOTTOM", List.of(NEWS));
        ToolArrangement arrangement = new ToolArrangement(order, Map.of(),
                Map.of("LEFT", 280.0, "RIGHT", 340.0), Map.of("LEFT", 0.6, "RIGHT", 0.55));
        for (String tool : openTools) arrangement = arrangement.withOpen(tool, true);
        return arrangement;
    }

    public static List<WorkspaceConfiguration> all() {
        String group = WorkspaceState.DEFAULT_GROUP;
        return List.of(
                new WorkspaceConfiguration("market", "Marktüberblick", defaultTools(List.of(WATCHLIST, NEWS)),
                        List.of(new PanelConfiguration(PanelKind.CHART, group, null, 0, 0)), Map.of()),
                new WorkspaceConfiguration("analysis", "Analyse", defaultTools(List.of(WATCHLIST, ASSISTANT, NEWS)),
                        List.of(new PanelConfiguration(PanelKind.CHART, group, null, 0, 0)), Map.of()),
                new WorkspaceConfiguration("trading", "Trading", defaultTools(List.of(WATCHLIST, PORTFOLIO, ORDER, NEWS)),
                        List.of(new PanelConfiguration(PanelKind.CHART, group, null, 0, 0),
                                new PanelConfiguration(PanelKind.QUOTE, group, null, 1, 0)), Map.of()),
                new WorkspaceConfiguration("portfolio", "Depot", defaultTools(List.of(PORTFOLIO, NEWS)),
                        List.of(new PanelConfiguration(PanelKind.PORTFOLIO, group, null, 0, 0),
                                new PanelConfiguration(PanelKind.CHART, group, null, 1, 0)), Map.of()));
    }

    public static Optional<WorkspaceConfiguration> byId(String id) {
        return all().stream().filter(template -> template.id().equals(id)).findFirst();
    }

    /** A bare perspective with the default tools and one chart. */
    public static WorkspaceConfiguration blank(String id, String name) {
        return new WorkspaceConfiguration(id, name, defaultTools(List.of(WATCHLIST)),
                List.of(new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, 0, 0)), Map.of());
    }
}
