package com.aresstack.aitrader.application.workspace;

import java.util.Locale;
import java.util.Optional;

/**
 * Every view the workspace can show. A panel of any kind may sit in one of the four tool slots
 * or as a free window in the central area; the kind only decides defaults and whether several
 * instances make sense.
 */
public enum PanelKind {
    CHART("Chart", true),
    QUOTE("Kurse", true),
    NEWS("Nachrichten", true),
    PORTFOLIO("Depot", false),
    WATCHLIST("Watchlist", true),
    SEARCH("Suche", false),
    ORDER("Order", false),
    ASSISTANT("KI-Assistent", false),
    ORDERS("Orders", true),
    TIMEFRAMES("Multi-Timeframe", true),
    INDICES("Marktübersicht", false),
    EXCHANGES("Börsenplätze", true),
    TIME_AND_SALES("Time & Sales", true),
    DEPTH("Markttiefe", true),
    /** Company profile, fundamentals and dividends of the selected security. */
    COMPANY("Unternehmen", true),
    /** Analyst ratings of the selected security. */
    ANALYSTS("Analysten", true),
    /** Warrant finder; the selection is offered as the underlying. */
    WARRANTS("Optionsscheine", true),
    /** Certificate finder; the selection is offered as the underlying. */
    CERTIFICATES("Zertifikate", true),
    /** Versioned trade plan with its thesis for the selected instrument. */
    TRADE_PLAN("Handelsplan", false),
    /** Products measured against a plan: maturities, scenarios, costs. */
    PRODUCT_COMPARISON("Produktvergleich", true),
    /** Watched positions with plan, limits, free pieces and exit signals. */
    POSITIONS("Positionsüberwachung", false),
    /** Strategy catalogue, parameters and signals. */
    STRATEGIES("Strategien", false),
    /** Imported history, replays and the virtual parallel portfolio. */
    EVALUATION("Auswertung", true),
    /** Saved stock screener profiles and their hit lists. */
    SCREENER("Screener", false),
    /** Sectors and industries compared with the stock and the index. */
    SECTORS("Branchen", false),
    /** Treemap of a stock universe by market value and return. */
    MARKET_MAP("Marktkarte", false),
    /** Earnings, dividends and economic releases. */
    EVENT_CALENDAR("Ereigniskalender", false),
    /** ETF screener with the costs from entry to exit. */
    ETF_SCREENER("ETF-Screener", false),
    /** Publicly reported insider trades of the selected stock. */
    INSIDER_TRADES("Insidergeschäfte", true),
    /** The price sources of an underlying side by side, with age and quality. */
    QUOTE_SOURCES("Kursquellen", true),
    /** One stock at a glance: news, events and sector environment. */
    STOCK_BRIEFING("Aktienüberblick", true),
    /** The globe: day and night, the trading places and which of them are open. */
    WORLD("Weltlage", false);

    private final String label;
    private final boolean multiInstance;

    PanelKind(String label, boolean multiInstance) {
        this.label = label;
        this.multiInstance = multiInstance;
    }

    public String label() {
        return label;
    }

    /**
     * Kinds that show one instrument: they start without one when opened fresh, offer a compact
     * instrument search and accept instruments dropped from watchlists, searches and finders.
     */
    public boolean instrumentBound() {
        return switch (this) {
            case CHART, QUOTE, NEWS, TIMEFRAMES, EXCHANGES, TIME_AND_SALES, DEPTH, COMPANY, ANALYSTS,
                 INSIDER_TRADES, QUOTE_SOURCES, STOCK_BRIEFING -> true;
            default -> false;
        };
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
