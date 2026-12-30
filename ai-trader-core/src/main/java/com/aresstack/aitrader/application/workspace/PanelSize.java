package com.aresstack.aitrader.application.workspace;

/**
 * How much room a window of a kind needs in the central area, title bar included, in pixels. Below its
 * least size the content is cut off; at its good size it reads well; beyond its most it only gets emptier.
 *
 * <p>{@link WindowPlaces} divides the area by these numbers, so they are the one place to change when a
 * window turns out too narrow or too low for what it shows.
 */
public record PanelSize(double leastWidth, double leastHeight, double goodWidth, double goodHeight,
                        double mostWidth, double mostHeight) {
    /** No limit: the window has something to show in any size, like a chart or a long table. */
    public static final double ANY = Double.POSITIVE_INFINITY;

    /** A window that makes use of whatever room it gets. */
    private static PanelSize open(double leastWidth, double leastHeight, double goodWidth, double goodHeight) {
        return new PanelSize(leastWidth, leastHeight, goodWidth, goodHeight, ANY, ANY);
    }

    /** A list in a narrow column: more lines help, more width does not. */
    private static PanelSize column(double leastWidth, double leastHeight, double goodWidth, double goodHeight, double mostWidth) {
        return new PanelSize(leastWidth, leastHeight, goodWidth, goodHeight, mostWidth, ANY);
    }

    public static PanelSize of(PanelKind kind) {
        return switch (kind) {
            case CHART -> open(320, 220, 760, 440);
            case TIMEFRAMES -> open(400, 220, 900, 340);
            case QUOTE -> new PanelSize(230, 160, 340, 240, 480, 340);
            case DEPTH -> new PanelSize(320, 200, 620, 360, 900, 680);
            case TIME_AND_SALES -> column(240, 200, 400, 420, 560);
            case VOLATILITY -> new PanelSize(230, 240, 320, 380, 520, 560);
            case EXCHANGES -> open(380, 160, 820, 340);
            case QUOTE_SOURCES -> open(300, 220, 640, 400);
            case WATCHLIST -> column(240, 200, 360, 420, 640);
            case SEARCH, INDICES -> column(240, 200, 400, 420, 640);
            case NEWS -> column(260, 180, 460, 420, 760);
            case DATA_SOURCES -> open(420, 220, 820, 500);
            // Tables of several years, and lines over them on one of its tabs.
            case COMPANY, ANALYSTS, FUNDAMENTAL_CHART -> column(300, 260, 760, 600, 1200);
            case INSIDER_TRADES -> open(360, 200, 720, 360);
            case ORDER -> new PanelSize(280, 380, 340, 560, 440, 760);
            case ORDERS, POSITIONS -> open(400, 160, 820, 340);
            case PORTFOLIO -> open(400, 240, 860, 520);
            // Four steps with a chart among them; what comes of the plan stands beside them once there is room.
            case TRADE_PLAN -> open(480, 420, 1240, 820);
            case ALERTS -> open(400, 260, 720, 420);
            case ASSISTANT -> column(300, 300, 480, 600, 960);
            case WARRANTS, CERTIFICATES, PRODUCT_COMPARISON -> open(480, 320, 900, 520);
            case SECTORS -> open(460, 320, 920, 540);
            case ETF_SCREENER -> open(460, 320, 1200, 660);
            case EVENT_CALENDAR -> open(400, 260, 920, 540);
            case MARKET_MAP -> open(400, 280, 920, 540);
            case WORLD -> open(440, 340, 1100, 760);
            // Pages one reads and works in, with a list beside what is chosen in it. In a corner beside a chart they are
            // of no use: where the area cannot give them this much, they lie on other windows like a second tab.
            case STOCK_BRIEFING -> open(480, 420, 900, 700);
            case SCHOOL, IDEAS, JOURNAL, PULLBACKS -> open(620, 440, 1100, 720);
            case LAB, INSIGHT, WHITEBOARD, EVALUATION -> open(560, 400, 1000, 660);
            // One above the other when it is narrow, side by side when it is wide.
            case STRATEGIES -> open(560, 420, 1200, 760);
            // The list of signals, and beside it the record of one with the shares that show it.
            case HIT_RATES -> open(560, 400, 1160, 700);
            // Searches, their hits and the chart of a hit beside each other.
            case SCREENER -> open(560, 400, 1160, 660);
            case TODAY -> open(620, 460, 1200, 860);
        };
    }

    /** What several windows need that share one place: each of them has to be readable there. */
    PanelSize and(PanelSize other) {
        return new PanelSize(Math.max(leastWidth, other.leastWidth), Math.max(leastHeight, other.leastHeight),
                Math.max(goodWidth, other.goodWidth), Math.max(goodHeight, other.goodHeight),
                Math.max(mostWidth, other.mostWidth), Math.max(mostHeight, other.mostHeight));
    }

    boolean fits(double width, double height) {
        return width >= leastWidth - 0.5 && height >= leastHeight - 0.5;
    }

    /** From 0 to 1: how close a window of this size comes to its good size. */
    double comfort(double width, double height) {
        return Math.min(1, width / goodWidth) * Math.min(1, height / goodHeight);
    }
}
