package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration.PanelConfiguration;
import com.aresstack.aitrader.domain.ChartRange;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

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
    /** Template id of the perspective in which the next trade is planned. */
    public static final String PLANNING_ID = "planning";
    /** Template id of the perspective for one security with all its venues; not offered any more, see {@link #retired()}. */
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
     * The side panels every perspective has in their default slots, plus the panels of its own.
     *
     * @param open kinds that start open in their slot; an entry such as "Analysten" opens its window on that tab
     * @param own  panels for the central area, or for a slot they are not at home in; a kind listed here is left out of the
     *             usual ones
     */
    public static List<PanelConfiguration> panels(Set<PanelKind> open, List<PanelConfiguration> own) {
        List<PanelConfiguration> result = new ArrayList<>();
        Set<PanelKind> ownKinds = new java.util.HashSet<>();
        for (PanelConfiguration panel : own) ownKinds.add(panel.kind());
        for (PanelKind kind : List.of(PanelKind.WATCHLIST, PanelKind.SEARCH, PanelKind.PORTFOLIO, PanelKind.INDICES,
                PanelKind.ASSISTANT, PanelKind.ORDER, PanelKind.NEWS, PanelKind.COMPANY)) {
            if (ownKinds.contains(kind)) continue;
            // News, the order ticket and the company follow group A like the chart; the others are independent.
            String group = kind == PanelKind.NEWS || kind == PanelKind.ORDER || kind == PanelKind.COMPANY ? WorkspaceState.DEFAULT_GROUP : null;
            Optional<PanelKind> entry = open.stream().filter(wanted -> wanted.window() == kind).findFirst();
            result.add(new PanelConfiguration(kind, group, entry.map(PanelSettings::defaultsFor).orElse(null), 0, 0, null, false,
                    defaultPlacement(kind).orElseThrow(), entry.isPresent()));
        }
        result.addAll(own);
        return result;
    }

    /**
     * The built-in perspectives in tab order, which is the order of the work: see what is going on, understand one
     * security, plan the next trade, find the product for it, trade, look after the depot. No two of them show nearly the
     * same. The middle is divided in shares; where its windows need the width, a side column starts closed and its tools
     * stay one click away in the rail.
     */
    public static List<WorkspaceConfiguration> all() {
        return List.of(
                today(),
                // The indices at the left, one market as a map with the chart of what was chosen and what is due below it, and
                // at the right the news that matter to everyone, not those about one share.
                template("market", "Marktüberblick", Set.of(PanelKind.INDICES),
                        docked(PanelKind.NEWS, new PanelSettings.NewsSettings(StoryFilter.Scope.IMPORTANT), "RIGHT_BOTTOM"),
                        window(PanelKind.MARKET_MAP, 0, 0, 1, 0.55),
                        window(PanelKind.CHART, 0, 0.55, 0.45, 0.45), window(PanelKind.EVENT_CALENDAR, 0.45, 0.55, 0.55, 0.45)),
                // The globe fills the middle; watchlist and news stay within reach at the sides.
                template(WORLD_ID, "Weltlage", Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                        window(PanelKind.WORLD, 0, 0, 1, 1)),
                // One security in depth: its course over a year, what is known about it on one page, its news and an advisor to ask.
                template("analysis", "Analyse", Set.of(PanelKind.WATCHLIST, PanelKind.ASSISTANT, PanelKind.NEWS),
                        chart(ChartRange.ONE_YEAR, 0, 0, 1, 0.39), window(PanelKind.STOCK_BRIEFING, 0, 0.39, 1, 0.61)),
                planning(),
                // The underlying on top, below it the two finders beside each other.
                template("derivatives", "Derivate", Set.of(PanelKind.WATCHLIST),
                        window(PanelKind.CHART, 0, 0, 1, 0.45),
                        window(PanelKind.WARRANTS, 0, 0.45, 0.5, 0.55), window(PanelKind.CERTIFICATES, 0.5, 0.45, 0.5, 0.55)),
                // Everything for one order in sight: chart, where it costs least, the order book and the order ticket.
                template("trading", "Trading", Set.of(PanelKind.WATCHLIST, PanelKind.PORTFOLIO, PanelKind.ORDER),
                        window(PanelKind.CHART, 0, 0, 1, 0.6),
                        window(PanelKind.EXCHANGES, 0, 0.6, 0.56, 0.4), window(PanelKind.DEPTH, 0.56, 0.6, 0.44, 0.4)),
                // The depot large, beside it chart and news of the holding chosen in it.
                template("portfolio", "Depot", Set.of(),
                        window(PanelKind.PORTFOLIO, 0, 0, 0.58, 1),
                        window(PanelKind.CHART, 0.58, 0, 0.42, 0.58), window(PanelKind.NEWS, 0.58, 0.58, 0.42, 0.42)));
    }

    /**
     * Templates that are not offered any more. Who has one open keeps it and can put it back in its order. To offer one
     * again it only has to move to {@link #all()}.
     */
    private static List<WorkspaceConfiguration> retired() {
        return List.of(
                // One security with its price in detail. "Analyse" has its page and its news now, "Trading" its venues.
                template(VENUES_ID, "Einzelwert", Set.of(PanelKind.WATCHLIST, PanelKind.NEWS),
                        window(PanelKind.CHART, 0, 0, 1, 0.54),
                        window(PanelKind.EXCHANGES, 0, 0.54, 0.6, 0.46), window(PanelKind.TIME_AND_SALES, 0.6, 0.54, 0.4, 0.46)));
    }

    /**
     * From left to right the way to the next trade: a share from the watchlist or the screener, which strategy has worked
     * with it and what its chart says, and the plan for it. The shares of the middle are the least with which the
     * strategies and the plan can be read on a small notebook.
     */
    private static WorkspaceConfiguration planning() {
        return template(PLANNING_ID, "Handel planen", Set.of(PanelKind.WATCHLIST),
                docked(PanelKind.SCREENER, null, "LEFT_BOTTOM"),
                window(PanelKind.STRATEGIES, 0, 0, 0.54, 0.61), chart(ChartRange.SIX_MONTHS, 0, 0.61, 0.54, 0.39),
                window(PanelKind.TRADE_PLAN, 0.54, 0, 0.46, 1));
    }

    /** The day on one page, the whole middle for it; every side window is one click away. */
    private static WorkspaceConfiguration today() {
        return template(TODAY_ID, "Heute", Set.of(), window(PanelKind.TODAY, 0, 0, 1, 1));
    }

    private static WorkspaceConfiguration template(String id, String name, Set<PanelKind> open, PanelConfiguration... own) {
        return new WorkspaceConfiguration(id, name, defaultTools(), panels(open, List.of(own)), Map.of());
    }

    /**
     * A window of the middle at a share of the area. One that shows an instrument shows that of the
     * perspective, and a product finder looks for products on it.
     */
    private static PanelConfiguration window(PanelKind kind, double x, double y, double width, double height) {
        return window(kind, null, x, y, width, height);
    }

    private static PanelConfiguration window(PanelKind kind, PanelSettings settings, double x, double y, double width, double height) {
        return new PanelConfiguration(kind, link(kind), settings, 0, 0, PanelBounds.share(x, y, width, height), false);
    }

    /** A side window that starts open in a slot it is not at home in, or with settings of its own. */
    private static PanelConfiguration docked(PanelKind kind, PanelSettings settings, String slot) {
        return new PanelConfiguration(kind, link(kind), settings, 0, 0, null, false, slot, true);
    }

    private static String link(PanelKind kind) {
        return switch (kind) {
            // Both begin with what the user looks at and go along with it, so a choice in a list reaches all of a perspective.
            case STRATEGIES, TRADE_PLAN -> WorkspaceState.FOCUS_GROUP;
            default -> kind.instrumentBound() ? WorkspaceState.DEFAULT_GROUP : null;
        };
    }

    /** A chart that starts with more than the present day. */
    private static PanelConfiguration chart(ChartRange range, double x, double y, double width, double height) {
        return window(PanelKind.CHART, PanelSettings.ChartSettings.defaults().withRange(range), x, y, width, height);
    }

    /** A template of this version or one that is not offered any more. */
    public static Optional<WorkspaceConfiguration> byId(String id) {
        return Stream.concat(all().stream(), retired().stream()).filter(template -> template.id().equals(id)).findFirst();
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
