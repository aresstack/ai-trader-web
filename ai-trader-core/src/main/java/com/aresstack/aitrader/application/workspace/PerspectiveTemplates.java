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
    /** Template id of the perspective the program starts with: the day on one page. */
    public static final String TODAY_ID = "today";
    /** Template id of the perspective for one security, with all its venues; it was called venue comparison before. */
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
            case ASSISTANT, ORDER -> "RIGHT_TOP";
            case NEWS, ORDERS, COMPANY, ANALYSTS, FUNDAMENTAL_CHART, INSIDER_TRADES, ALERTS, VOLATILITY -> "RIGHT_BOTTOM";
            case CHART, QUOTE, TIMEFRAMES, EXCHANGES, TIME_AND_SALES, DEPTH, WARRANTS, CERTIFICATES,
                 PRODUCT_COMPARISON, STRATEGIES, EVALUATION, SCREENER, SECTORS, MARKET_MAP, EVENT_CALENDAR,
                 ETF_SCREENER, QUOTE_SOURCES, STOCK_BRIEFING, WORLD, INSIGHT, WHITEBOARD, DATA_SOURCES,
                 TODAY, PULLBACKS, IDEAS, JOURNAL, HIT_RATES, LAB, SCHOOL, TRADE_PLAN -> null;
        });
    }

    /**
     * Column widths and top shares shared by all templates. A width of at most 1 is a share of the
     * window, so the middle keeps enough room on a small screen; one the user dragged is in pixels.
     */
    public static ToolArrangement defaultTools() {
        return new ToolArrangement(Map.of(), Map.of(), Map.of("LEFT", 0.19, "RIGHT", 0.235), Map.of("LEFT", 0.58, "RIGHT", 0.55));
    }

    /**
     * The side panels in their default slots plus the given central panels.
     *
     * @param open    kinds that start open in their slot; an entry such as "Analysten" opens its window on that tab
     * @param central panels for the central area; a kind listed here is left out of the side
     */
    public static List<PanelConfiguration> panels(Set<PanelKind> open, List<PanelConfiguration> central) {
        List<PanelConfiguration> result = new ArrayList<>();
        Set<PanelKind> centralKinds = new java.util.HashSet<>();
        for (PanelConfiguration panel : central) centralKinds.add(panel.kind());
        for (PanelKind kind : List.of(PanelKind.WATCHLIST, PanelKind.SEARCH, PanelKind.PORTFOLIO, PanelKind.INDICES,
                PanelKind.ASSISTANT, PanelKind.ORDER, PanelKind.NEWS, PanelKind.COMPANY)) {
            if (centralKinds.contains(kind)) continue;
            // News, the order ticket and the company follow group A like the chart; the others are independent.
            String group = kind == PanelKind.NEWS || kind == PanelKind.ORDER || kind == PanelKind.COMPANY ? WorkspaceState.DEFAULT_GROUP : null;
            Optional<PanelKind> entry = open.stream().filter(wanted -> wanted.window() == kind).findFirst();
            result.add(new PanelConfiguration(kind, group, entry.map(PanelSettings::defaultsFor).orElse(null), 0, 0, null, false,
                    defaultPlacement(kind).orElseThrow(), entry.isPresent()));
        }
        result.addAll(central);
        return result;
    }

    /**
     * The built-in perspectives in tab order. The middle is divided in shares: a chart on top or at the
     * side as the thing to look at, beside it what belongs to the same instrument. Where the windows of
     * the middle need the width, a side column starts closed; its tools stay one click away in the rail.
     */
    public static List<WorkspaceConfiguration> all() {
        return List.of(
                today(),
                // The markets at the left, the chosen index or share in the middle with what is due today, the news at the right.
                template("market", "Marktüberblick", Set.of(PanelKind.WATCHLIST, PanelKind.INDICES, PanelKind.NEWS),
                        window(PanelKind.CHART, 0, 0, 1, 0.62),
                        window(PanelKind.QUOTE, 0, 0.62, 0.4, 0.38), window(PanelKind.EVENT_CALENDAR, 0.4, 0.62, 0.6, 0.38)),
                // One instrument in depth: the chart, its price over many spans, an advisor to ask and the analysts.
                template("analysis", "Analyse", Set.of(PanelKind.WATCHLIST, PanelKind.ASSISTANT, PanelKind.ANALYSTS),
                        window(PanelKind.CHART, 0, 0, 1, 0.62),
                        // The same kind of chart in its analysis mode; it follows the one above.
                        new PanelConfiguration(PanelKind.CHART, WorkspaceState.FOCUS_GROUP,
                                PanelSettings.ChartSettings.defaults().withAnalysis(true), 1, 0, PanelBounds.share(0, 0.62, 1, 0.38), false)),
                // Everything for one order in sight: chart, price, order book and the order ticket.
                template("trading", "Trading", Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER),
                        window(PanelKind.CHART, 0, 0, 1, 0.6),
                        window(PanelKind.QUOTE, 0, 0.6, 0.4, 0.4), window(PanelKind.DEPTH, 0.4, 0.6, 0.6, 0.4)),
                // The depot large, beside it chart and news of the holding chosen in it.
                template("portfolio", "Depot", Set.of(),
                        window(PanelKind.PORTFOLIO, 0, 0, 0.58, 1),
                        window(PanelKind.CHART, 0.58, 0, 0.42, 0.58), window(PanelKind.NEWS, 0.58, 0.58, 0.42, 0.42)),
                // One security with all there is about its price: chart, every venue, the trades and its news.
                template(VENUES_ID, "Einzelwert", Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                        window(PanelKind.CHART, 0, 0, 1, 0.54),
                        window(PanelKind.EXCHANGES, 0, 0.54, 0.6, 0.46), window(PanelKind.TIME_AND_SALES, 0.6, 0.54, 0.4, 0.46)),
                // The underlying on top, below it the two finders beside each other.
                template("derivatives", "Derivate", Set.of(PanelKind.WATCHLIST),
                        window(PanelKind.CHART, 0, 0, 1, 0.45),
                        window(PanelKind.WARRANTS, 0, 0.45, 0.5, 0.55), window(PanelKind.CERTIFICATES, 0.5, 0.45, 0.5, 0.55)),
                // The globe fills the middle; watchlist and news stay within reach at the sides.
                template(WORLD_ID, "Weltlage", Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                        window(PanelKind.WORLD, 0, 0, 1, 1)));
    }

    /** The day on one page, the whole middle for it; every side window is one click away. */
    private static WorkspaceConfiguration today() {
        return template(TODAY_ID, "Heute", Set.of(), window(PanelKind.TODAY, 0, 0, 1, 1));
    }

    private static WorkspaceConfiguration template(String id, String name, Set<PanelKind> open, PanelConfiguration... central) {
        return new WorkspaceConfiguration(id, name, defaultTools(), panels(open, List.of(central)), Map.of());
    }

    /**
     * A window of the middle at a share of the area. One that shows an instrument shows that of the
     * perspective, and a product finder looks for products on it.
     */
    private static PanelConfiguration window(PanelKind kind, double x, double y, double width, double height) {
        boolean follows = kind.instrumentBound();
        return new PanelConfiguration(kind, follows ? WorkspaceState.DEFAULT_GROUP : null, null, 0, 0,
                PanelBounds.share(x, y, width, height), false);
    }

    public static Optional<WorkspaceConfiguration> byId(String id) {
        return all().stream().filter(template -> template.id().equals(id)).findFirst();
    }

    /** The template a perspective was opened from; none for one the user built or copied. */
    public static Optional<WorkspaceConfiguration> origin(String perspectiveId) {
        // A second one of the same template is called "trading-2".
        return byId(perspectiveId.replaceFirst("-\\d+$", ""));
    }

    /** A bare perspective: the side panels with only the watchlist open, and an empty middle. */
    public static WorkspaceConfiguration blank(String id, String name) {
        return new WorkspaceConfiguration(id, name, defaultTools(), panels(Set.of(PanelKind.WATCHLIST),
                List.of()), Map.of());
    }
}
