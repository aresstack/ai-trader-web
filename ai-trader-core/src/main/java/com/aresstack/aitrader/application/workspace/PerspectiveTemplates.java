package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Built-in perspective templates. They are starting points the user may change, duplicate or
 * close; nothing in the application depends on a particular template existing.
 *
 * <p>Side panels and central windows are the same panels in different places: a template lists
 * every panel once with its placement (a tool slot or the centre) and whether it starts open.
 */
public final class PerspectiveTemplates {
    /** Kind identifiers accepted by {@code ShowTool}/{@code MoveTool} in place of a panel id. */
    public static final String WATCHLIST = PanelKind.WATCHLIST.id();
    public static final String SEARCH = PanelKind.SEARCH.id();
    public static final String PORTFOLIO = PanelKind.PORTFOLIO.id();
    public static final String ORDER = PanelKind.ORDER.id();
    public static final String NEWS = PanelKind.NEWS.id();
    public static final String ASSISTANT = PanelKind.ASSISTANT.id();
    /** Template id of the venue comparison perspective. */
    public static final String VENUES_ID = "venues";
    /** Template id of the perspective with the globe as its stage. */
    public static final String WORLD_ID = "world";

    private PerspectiveTemplates() {
    }

    /** Slot a kind goes to when opened without an explicit place; empty means the central area. */
    public static Optional<String> defaultPlacement(PanelKind kind) {
        return Optional.ofNullable(switch (kind) {
            case WATCHLIST, SEARCH -> "LEFT_TOP";
            case PORTFOLIO, INDICES, POSITIONS -> "LEFT_BOTTOM";
            case ASSISTANT, ORDER, TRADE_PLAN -> "RIGHT_TOP";
            case NEWS, ORDERS, COMPANY, ANALYSTS, INSIDER_TRADES, ALERTS -> "RIGHT_BOTTOM";
            case CHART, FUNDAMENTAL_CHART, QUOTE, TIMEFRAMES, EXCHANGES, TIME_AND_SALES, DEPTH, WARRANTS, CERTIFICATES,
                 PRODUCT_COMPARISON, STRATEGIES, EVALUATION, SCREENER, SECTORS, MARKET_MAP, EVENT_CALENDAR,
                 ETF_SCREENER, QUOTE_SOURCES, STOCK_BRIEFING, WORLD, INSIGHT, WHITEBOARD, NEWS_SUBSCRIPTIONS,
                 TODAY, PULLBACKS, IDEAS, JOURNAL, LAB, SCHOOL -> null;
        });
    }

    /** Column widths and top shares shared by all templates. */
    public static ToolArrangement defaultTools() {
        return new ToolArrangement(Map.of(), Map.of(), Map.of("LEFT", 280.0, "RIGHT", 340.0), Map.of("LEFT", 0.6, "RIGHT", 0.55));
    }

    /**
     * The six side panels in their default slots plus the given central panels.
     *
     * @param open    kinds that start open in their slot
     * @param central panels for the central area; a kind listed here is left out of the side
     */
    public static List<PanelConfiguration> panels(Set<PanelKind> open, List<PanelConfiguration> central) {
        List<PanelConfiguration> result = new ArrayList<>();
        Set<PanelKind> centralKinds = new java.util.HashSet<>();
        for (PanelConfiguration panel : central) centralKinds.add(panel.kind());
        for (PanelKind kind : List.of(PanelKind.WATCHLIST, PanelKind.SEARCH, PanelKind.PORTFOLIO, PanelKind.INDICES,
                PanelKind.ASSISTANT, PanelKind.ORDER, PanelKind.NEWS, PanelKind.COMPANY, PanelKind.ANALYSTS)) {
            if (centralKinds.contains(kind)) continue;
            // News, the order ticket and the security information follow group A like the chart; the others are independent.
            String group = kind == PanelKind.NEWS || kind == PanelKind.ORDER || kind == PanelKind.COMPANY || kind == PanelKind.ANALYSTS
                    ? WorkspaceState.DEFAULT_GROUP : null;
            result.add(new PanelConfiguration(kind, group, null, 0, 0, null, false,
                    defaultPlacement(kind).orElseThrow(), open.contains(kind)));
        }
        result.addAll(central);
        return result;
    }

    public static List<WorkspaceConfiguration> all() {
        String group = WorkspaceState.DEFAULT_GROUP;
        PanelConfiguration chart = new PanelConfiguration(PanelKind.CHART, group, null, 0, 0);
        return List.of(
                // Index watchlists on the left, the index catalog below them, quote and chart of the selection.
                new WorkspaceConfiguration("market", "Marktüberblick", defaultTools(),
                        panels(Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS),
                                List.of(placed(PanelKind.CHART, 12, 12, 760, 440), placed(PanelKind.QUOTE, 12, 464, 360, 220))),
                        Map.of()),
                new WorkspaceConfiguration("analysis", "Analyse", defaultTools(),
                        panels(Set.of(PanelKind.WATCHLIST, PanelKind.ASSISTANT, PanelKind.NEWS),
                                // The second window is the same chart kind switched to its analysis mode.
                                List.of(chart, new PanelConfiguration(PanelKind.CHART, group,
                                        PanelSettings.ChartSettings.defaults().withAnalysis(true), 1, 0))), Map.of()),
                new WorkspaceConfiguration("trading", "Trading", defaultTools(),
                        panels(Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER, PanelKind.NEWS),
                                List.of(chart, new PanelConfiguration(PanelKind.QUOTE, group, null, 1, 0))), Map.of()),
                new WorkspaceConfiguration("portfolio", "Depot", defaultTools(),
                        panels(Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                                List.of(new PanelConfiguration(PanelKind.PORTFOLIO, null, null, 0, 0),
                                        new PanelConfiguration(PanelKind.CHART, group, null, 1, 0))), Map.of()),
                // Until a dedicated venue table exists: search for the instrument, compare the quote of the
                // chosen venue with the order ticket's venue choice and the chart.
                new WorkspaceConfiguration(VENUES_ID, "Handelsplatzvergleich", defaultTools(),
                        panels(Set.of(PanelKind.SEARCH, PanelKind.ORDER, PanelKind.NEWS),
                                List.of(placed(PanelKind.QUOTE, 12, 12, 360, 220), placed(PanelKind.CHART, 12, 244, 760, 440))),
                        Map.of()),
                // Derivatives: the chart on top, the two finders below it; the company panel open at the side.
                new WorkspaceConfiguration("derivatives", "Derivate", defaultTools(),
                        panels(Set.of(PanelKind.WATCHLIST, PanelKind.COMPANY),
                                List.of(placed(PanelKind.CHART, 12, 12, 760, 280), placed(PanelKind.WARRANTS, 12, 304, 760, 330),
                                        new PanelConfiguration(PanelKind.CERTIFICATES, WorkspaceState.DEFAULT_GROUP, null, 2, 0))),
                        Map.of()),
                // The globe fills the centre; watchlist and news stay within reach at the sides.
                new WorkspaceConfiguration(WORLD_ID, "Weltlage", defaultTools(),
                        panels(Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                                List.of(new PanelConfiguration(PanelKind.WORLD, null, null, 0, 0, null, true))),
                        Map.of()));
    }

    /**
     * A central panel of group A at a fixed place, sized for small screens, so panels that start
     * together do not cover each other (unplaced windows cascade from the top-left corner).
     */
    private static PanelConfiguration placed(PanelKind kind, double x, double y, double width, double height) {
        return new PanelConfiguration(kind, WorkspaceState.DEFAULT_GROUP, null, 0, 0, new PanelBounds(x, y, width, height),
                false);
    }

    public static Optional<WorkspaceConfiguration> byId(String id) {
        return all().stream().filter(template -> template.id().equals(id)).findFirst();
    }

    /** A bare perspective with the side panels, only the watchlist open, and one chart. */
    public static WorkspaceConfiguration blank(String id, String name) {
        return new WorkspaceConfiguration(id, name, defaultTools(), panels(Set.of(PanelKind.WATCHLIST),
                List.of(new PanelConfiguration(PanelKind.CHART, WorkspaceState.DEFAULT_GROUP, null, 0, 0))), Map.of());
    }
}
