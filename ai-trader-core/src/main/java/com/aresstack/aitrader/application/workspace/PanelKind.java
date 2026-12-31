package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.MarketScope;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Every view the workspace can show. A panel of any kind may sit in one of the four tool slots
 * or as a free window in the central area; the kind only decides defaults and whether several
 * instances make sense.
 *
 * <p>Adding a view: the third argument is its submenu under "Fenster öffnen" ({@link PanelGroup}).
 * It is required, so a view cannot be added without a place in the menu; a view that deliberately
 * has no menu entry is listed in {@link #inMenu()}. A kind whose window is still being built is a
 * slot: the desktop offers it only once a feature has registered its view.
 */
public enum PanelKind {
    CHART("Chart", true, PanelGroup.PRICES),
    QUOTE("Kurse", true, PanelGroup.PRICES),
    NEWS("Nachrichten", true, PanelGroup.ANALYSIS),
    PORTFOLIO("Depot", false, PanelGroup.TRADING),
    WATCHLIST("Watchlist", true, PanelGroup.PRICES),
    SEARCH("Suche", false, PanelGroup.FINDERS),
    ORDER("Order", false, PanelGroup.TRADING),
    ASSISTANT("KI-Assistent", false, PanelGroup.ANALYSIS),
    ORDERS("Orders", true, PanelGroup.TRADING),
    TIMEFRAMES("Multi-Timeframe", true, PanelGroup.PRICES),
    /** The day on one page: the market, the own values, what moved and what is due. */
    TODAY("Heute", false, PanelGroup.MARKET),
    INDICES("Marktübersicht", false, PanelGroup.MARKET),
    EXCHANGES("Börsenplätze", true, PanelGroup.PRICES),
    TIME_AND_SALES("Time & Sales", true, PanelGroup.PRICES),
    DEPTH("Markttiefe", true, PanelGroup.PRICES),
    /** How much the selected security fluctuates, and how much the market expects it to. */
    VOLATILITY("Volatilität", true, PanelGroup.PRICES),
    /** The company behind the selected security on six tabs, see {@link CompanyTab}. */
    COMPANY("Unternehmen", true, PanelGroup.ANALYSIS),
    /** An entry only: the tab with the analysts' ratings of {@link #COMPANY}. */
    ANALYSTS("Analysten", true, PanelGroup.ANALYSIS),
    /** An entry only: the tab of {@link #COMPANY} with the figures as lines over the years. */
    FUNDAMENTAL_CHART("Kennzahlen", true, PanelGroup.ANALYSIS),
    /** Warrants that fit what the user expects of the selected share. */
    WARRANTS("Optionsscheine", true, PanelGroup.FINDERS),
    /** Certificates and knock-outs that fit what the user expects of the selected share. */
    CERTIFICATES("Zertifikate", true, PanelGroup.FINDERS),
    /** Versioned trade plan with its thesis for the selected instrument. */
    TRADE_PLAN("Handelsplan", false, PanelGroup.TRADING),
    /** Products measured against a plan: maturities, scenarios, costs. */
    PRODUCT_COMPARISON("Produktvergleich", true, PanelGroup.FINDERS),
    /** Watched positions with plan, limits, free pieces and exit signals. */
    POSITIONS("Positionsüberwachung", false, PanelGroup.TRADING),
    /** The strategies, checked against the past years of the selected security, and what each says now. */
    STRATEGIES("Strategien", true, PanelGroup.TRADING),
    /** Imported history, replays and the virtual parallel portfolio. */
    EVALUATION("Auswertung", true, PanelGroup.TRADING),
    /** Saved stock screener profiles and their hit lists. */
    SCREENER("Screener", false, PanelGroup.FINDERS),
    /** Sectors and industries compared with the stock and the index. */
    SECTORS("Branchen", false, PanelGroup.MARKET),
    /** Treemap of a stock universe by market value and return. */
    MARKET_MAP("Marktkarte", false, PanelGroup.MARKET),
    /** Earnings, dividends and economic releases. */
    EVENT_CALENDAR("Ereigniskalender", false, PanelGroup.MARKET),
    /** ETF screener with the costs from entry to exit. */
    ETF_SCREENER("ETF-Screener", false, PanelGroup.FINDERS),
    /** Publicly reported insider trades of the selected stock. */
    INSIDER_TRADES("Insidergeschäfte", true, PanelGroup.ANALYSIS),
    /** Where the price of a security comes from, how old it is and whether the others agree. */
    QUOTE_SOURCES("Kursquellen", true, PanelGroup.PRICES),
    /** One stock at a glance: news, events and sector environment. */
    STOCK_BRIEFING("Aktienüberblick", true, PanelGroup.ANALYSIS),
    /** The globe: day and night, the trading places and which of them are open. */
    WORLD("Weltlage", false, PanelGroup.MARKET),
    /** Investment hypotheses with their stored, versioned reports and the analysis methods behind them. */
    INSIGHT("Investmentanalyse", false, PanelGroup.ANALYSIS),
    /** The sheet advisors and the user draw on together; everything on it is SVG. */
    WHITEBOARD("Whiteboard", false, PanelGroup.ANALYSIS),
    /** Every outside provider: whether it delivers right now, why not, and the step that helps. */
    DATA_SOURCES("Datenquellen", false, PanelGroup.ANALYSIS),
    /** Alarms on prices, moves, indicators, news and dates, and what they reported. */
    ALERTS("Kursalarme", false, PanelGroup.PRICES),
    /** Stocks that fell: why, and what followed similar falls. */
    PULLBACKS("Rücksetzer", false, PanelGroup.FINDERS),
    /** What could be bought or sold right now, each idea with its reasons and its record. */
    IDEAS("Handelsideen", false, PanelGroup.TRADING),
    /** Every trade with its reason and its outcome, and what can be learned from them. */
    JOURNAL("Handelstagebuch", false, PanelGroup.TRADING),
    /** How often each pattern and signal was right in the past, and which shares show it now. */
    HIT_RATES("Trefferquoten", false, PanelGroup.ANALYSIS),
    /** The research advisor's workbench: calculations on the program's data and their results. */
    LAB("Forschungslabor", false, PanelGroup.ANALYSIS),
    /** Lessons shown in the running program, the glossary and the help. */
    SCHOOL("Trading-Schule", false, PanelGroup.LEARNING);

    private final String label;
    private final boolean multiInstance;
    private final PanelGroup group;

    PanelKind(String label, boolean multiInstance, PanelGroup group) {
        this.label = label;
        this.multiInstance = multiInstance;
        this.group = java.util.Objects.requireNonNull(group, "group");
    }

    /** The submenu of "Fenster öffnen" this view is listed in. */
    public PanelGroup group() {
        return group;
    }

    /**
     * Whether "Fenster öffnen" lists this view. The order list belongs to the depot window, the
     * multi-timeframe analysis is a mode of the chart window, and where a price comes from is one click
     * behind the price in the window "Kurse"; stored panels of all three still open.
     */
    public boolean inMenu() {
        return this != ORDERS && this != TIMEFRAMES && this != QUOTE_SOURCES;
    }

    public String label() {
        return label;
    }

    /**
     * The window this entry opens: itself, or the one it is a tab of ({@link CompanyTab#of}). No open window is of
     * a kind that is an entry only.
     */
    public PanelKind window() {
        return this == ANALYSTS || this == FUNDAMENTAL_CHART ? COMPANY : this;
    }

    /**
     * Kinds that show one instrument. Their windows name it in the title, accept another one by search or
     * drop, can be linked, and the linked windows follow them while they have the focus.
     */
    public boolean instrumentBound() {
        return switch (this) {
            case CHART, QUOTE, NEWS, TIMEFRAMES, EXCHANGES, TIME_AND_SALES, DEPTH, COMPANY, ANALYSTS,
                 FUNDAMENTAL_CHART, INSIDER_TRADES, QUOTE_SOURCES, STOCK_BRIEFING, WARRANTS, CERTIFICATES, PRODUCT_COMPARISON,
                 VOLATILITY, STRATEGIES, EVALUATION, TRADE_PLAN, ORDER -> true;
            default -> false;
        };
    }

    /**
     * What the list of such a window can be narrowed to: to a place, to a line of business, to both or, like every
     * window that shows one instrument only, to neither. The news are both, a list and the news of one instrument. A
     * choice in one window narrows all windows linked with it as far as they are named here; the desktop hands it to the
     * window with {@code WorkspacePanel.scopeChanged}.
     */
    public Set<MarketScope.Part> narrowedBy() {
        return switch (this) {
            case INDICES, WORLD, NEWS, EVENT_CALENDAR -> Set.of(MarketScope.Part.PLACE, MarketScope.Part.BRANCH);
            default -> Set.of();
        };
    }

    /** Kinds with a list to pick an instrument from, such as the companies named in the news: a pick goes where the window's link leads. */
    public boolean lists() {
        return switch (this) {
            case NEWS, WATCHLIST, PORTFOLIO, ORDERS, SEARCH, INDICES, POSITIONS, SCREENER, SECTORS, MARKET_MAP, EVENT_CALENDAR,
                 ETF_SCREENER, WORLD, TODAY, ALERTS, PULLBACKS, IDEAS, JOURNAL, HIT_RATES -> true;
            default -> false;
        };
    }

    /** Whether the windows of this kind can be linked with others. */
    public boolean linkable() {
        return instrumentBound() || lists() || !narrowedBy().isEmpty();
    }

    /**
     * Kinds with tabs the user opens and closes, each for an instrument and with a chain of its own, see {@link PanelTab}.
     * The views of the window "Unternehmen" are something else: they all show the same company ({@link CompanyTab}).
     */
    public boolean tabbed() {
        return this == WARRANTS || this == CERTIFICATES;
    }

    /**
     * Kinds that tell about the company or the market behind an instrument. A warrant or a certificate has no news,
     * ratings or figures of its own, and its past says nothing about a rule for buying, so with one chosen these windows
     * show the share or index behind it. The page of one stock is not among them: it shows the product and what is
     * behind it by itself.
     */
    public boolean aboutUnderlying() {
        return switch (this) {
            case NEWS, COMPANY, ANALYSTS, FUNDAMENTAL_CHART, INSIDER_TRADES, STRATEGIES, EVALUATION -> true;
            default -> false;
        };
    }

    /**
     * Kinds that make sense for a warrant or a certificate as well as for what is behind it, so that the user decides in
     * each window which of the two it shows, see {@link PanelState#showsUnderlying()}.
     */
    public boolean choosesUnderlying() {
        return this == CHART;
    }

    /**
     * Instance strategy per kind. A plain open always focuses the existing instance; kinds that
     * allow several instances (charts of different instruments, watchlists per strategy, general
     * next to instrument news, several quote boards) may deliberately open an additional view.
     */
    public boolean multiInstance() {
        return multiInstance;
    }

    /** Stable lower-case identifier used by commands and stored files, e.g. {@code "order"}. */
    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Optional<PanelKind> parse(String text) {
        if (text == null) return Optional.empty();
        for (PanelKind kind : values()) {
            if (kind.name().equalsIgnoreCase(text)) return Optional.of(kind);
        }
        return Optional.empty();
    }
}
