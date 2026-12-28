package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import static com.aresstack.aitrader.analysis.pattern.PatternCategory.CANDLE;
import static com.aresstack.aitrader.analysis.pattern.PatternCategory.CHART;
import static com.aresstack.aitrader.analysis.pattern.PatternCategory.TREND;
import static com.aresstack.aitrader.analysis.pattern.PatternDirection.BEARISH;
import static com.aresstack.aitrader.analysis.pattern.PatternDirection.BULLISH;
import static com.aresstack.aitrader.analysis.pattern.PatternDirection.NEUTRAL;

/**
 * The catalogue of issue 32: 17 chart formations, 44 candlestick patterns (each direction is a
 * kind of its own) and the automatic trend detection. The direction is the traditional reading
 * of the shape; formations that can break either way are neutral until they do.
 *
 * <p>The id is stable and is what settings store; names may change.
 */
public enum PatternKind {
    // ── Chart formations (17) ──────────────────────────────────
    BEARISH_FLAG("bearish-flag", "Bärische Flagge", "Bearish Flag", "Fl", CHART, BEARISH, false),
    BULLISH_FLAG("bullish-flag", "Bullische Flagge", "Bullish Flag", "Fl", CHART, BULLISH, false),
    CUP_AND_HANDLE("cup-and-handle", "Tasse mit Henkel", "Cup and Handle", "CH", CHART, BULLISH, false),
    INVERTED_CUP_AND_HANDLE("inverted-cup-and-handle", "Umgekehrte Tasse mit Henkel", "Inverted Cup and Handle", "ICH", CHART, BEARISH, false),
    DOUBLE_BOTTOM("double-bottom", "Doppelboden", "Double Bottom", "DB", CHART, BULLISH, false),
    DOUBLE_TOP("double-top", "Doppeltop", "Double Top", "DT", CHART, BEARISH, false),
    ELLIOTT_WAVE("elliott-wave", "Elliott-Welle (Impuls)", "Elliott Wave", "EW", CHART, NEUTRAL, false),
    HEAD_AND_SHOULDERS("head-and-shoulders", "Kopf-Schulter", "Head and Shoulders", "KS", CHART, BEARISH, false),
    INVERTED_HEAD_AND_SHOULDERS("inverted-head-and-shoulders", "Umgekehrte Kopf-Schulter", "Inverted Head and Shoulders", "iKS", CHART, BULLISH, false),
    BEARISH_PENNANT("bearish-pennant", "Bärischer Wimpel", "Bearish Pennant", "Wi", CHART, BEARISH, false),
    BULLISH_PENNANT("bullish-pennant", "Bullischer Wimpel", "Bullish Pennant", "Wi", CHART, BULLISH, false),
    RECTANGLE("rectangle", "Rechteck", "Rectangle", "Re", CHART, NEUTRAL, false),
    TRIANGLE("triangle", "Dreieck", "Triangle", "Dr", CHART, NEUTRAL, false),
    TRIPLE_BOTTOM("triple-bottom", "Dreifachboden", "Triple Bottom", "TB", CHART, BULLISH, false),
    TRIPLE_TOP("triple-top", "Dreifachtop", "Triple Top", "TT", CHART, BEARISH, false),
    FALLING_WEDGE("falling-wedge", "Fallender Keil", "Falling Wedge", "Ke", CHART, BULLISH, false),
    RISING_WEDGE("rising-wedge", "Steigender Keil", "Rising Wedge", "Ke", CHART, BEARISH, false),

    // ── Automatic trend detection ──────────────────────────────
    AUTO_TREND("auto-trend", "Trendkanal", "Auto Trend", "Tr", TREND, NEUTRAL, false),

    // ── Candlestick patterns (44) ──────────────────────────────
    ABANDONED_BABY_BEARISH("abandoned-baby-bearish", "Abandoned Baby (bärisch)", "Abandoned Baby", "AB", CANDLE, BEARISH, false),
    ABANDONED_BABY_BULLISH("abandoned-baby-bullish", "Abandoned Baby (bullisch)", "Abandoned Baby", "AB", CANDLE, BULLISH, false),
    DARK_CLOUD_COVER("dark-cloud-cover", "Dark Cloud Cover", "Dark Cloud Cover", "DC", CANDLE, BEARISH, false),
    DOJI("doji", "Doji", "Doji", "D", CANDLE, NEUTRAL, true),
    DOJI_STAR_BEARISH("doji-star-bearish", "Doji Star (bärisch)", "Doji Star", "DS", CANDLE, BEARISH, false),
    DOJI_STAR_BULLISH("doji-star-bullish", "Doji Star (bullisch)", "Doji Star", "DS", CANDLE, BULLISH, false),
    DOWNSIDE_TASUKI_GAP("downside-tasuki-gap", "Downside Tasuki Gap", "Downside Tasuki Gap", "TG", CANDLE, BEARISH, false),
    DRAGONFLY_DOJI("dragonfly-doji", "Dragonfly Doji", "Dragonfly Doji", "DD", CANDLE, BULLISH, true),
    ENGULFING_BEARISH("engulfing-bearish", "Engulfing (bärisch)", "Engulfing", "E", CANDLE, BEARISH, false),
    ENGULFING_BULLISH("engulfing-bullish", "Engulfing (bullisch)", "Engulfing", "E", CANDLE, BULLISH, false),
    EVENING_DOJI_STAR("evening-doji-star", "Evening Doji Star", "Evening Doji Star", "EDS", CANDLE, BEARISH, false),
    EVENING_STAR("evening-star", "Evening Star", "Evening Star", "ES", CANDLE, BEARISH, false),
    FALLING_THREE_METHODS("falling-three-methods", "Falling Three Methods", "Falling Three Methods", "F3", CANDLE, BEARISH, false),
    FALLING_WINDOW("falling-window", "Falling Window (Kurslücke abwärts)", "Falling Window", "FW", CANDLE, BEARISH, false),
    GRAVESTONE_DOJI("gravestone-doji", "Gravestone Doji", "Gravestone Doji", "GD", CANDLE, BEARISH, true),
    HAMMER("hammer", "Hammer", "Hammer", "H", CANDLE, BULLISH, false),
    HANGING_MAN("hanging-man", "Hanging Man", "Hanging Man", "HM", CANDLE, BEARISH, false),
    HARAMI_BEARISH("harami-bearish", "Harami (bärisch)", "Harami", "Ha", CANDLE, BEARISH, false),
    HARAMI_BULLISH("harami-bullish", "Harami (bullisch)", "Harami", "Ha", CANDLE, BULLISH, false),
    HARAMI_CROSS_BEARISH("harami-cross-bearish", "Harami Cross (bärisch)", "Harami Cross", "HC", CANDLE, BEARISH, false),
    HARAMI_CROSS_BULLISH("harami-cross-bullish", "Harami Cross (bullisch)", "Harami Cross", "HC", CANDLE, BULLISH, false),
    INVERTED_HAMMER("inverted-hammer", "Inverted Hammer", "Inverted Hammer", "IH", CANDLE, BULLISH, false),
    KICKING_BEARISH("kicking-bearish", "Kicking (bärisch)", "Kicking", "K", CANDLE, BEARISH, false),
    KICKING_BULLISH("kicking-bullish", "Kicking (bullisch)", "Kicking", "K", CANDLE, BULLISH, false),
    LONG_LOWER_SHADOW("long-lower-shadow", "Langer unterer Schatten", "Long Lower Shadow", "LL", CANDLE, BULLISH, true),
    LONG_UPPER_SHADOW("long-upper-shadow", "Langer oberer Schatten", "Long Upper Shadow", "LU", CANDLE, BEARISH, true),
    MARUBOZU_BLACK("marubozu-black", "Marubozu (schwarz)", "Marubozu Black", "M", CANDLE, BEARISH, true),
    MARUBOZU_WHITE("marubozu-white", "Marubozu (weiß)", "Marubozu White", "M", CANDLE, BULLISH, true),
    MORNING_DOJI_STAR("morning-doji-star", "Morning Doji Star", "Morning Doji Star", "MDS", CANDLE, BULLISH, false),
    MORNING_STAR("morning-star", "Morning Star", "Morning Star", "MS", CANDLE, BULLISH, false),
    ON_NECK("on-neck", "On-Neck", "On-Neck", "ON", CANDLE, BEARISH, false),
    PIERCING("piercing", "Piercing", "Piercing", "P", CANDLE, BULLISH, false),
    RISING_THREE_METHODS("rising-three-methods", "Rising Three Methods", "Rising Three Methods", "R3", CANDLE, BULLISH, false),
    RISING_WINDOW("rising-window", "Rising Window (Kurslücke aufwärts)", "Rising Window", "RW", CANDLE, BULLISH, false),
    SHOOTING_STAR("shooting-star", "Shooting Star", "Shooting Star", "SS", CANDLE, BEARISH, false),
    SPINNING_TOP_BLACK("spinning-top-black", "Spinning Top (schwarz)", "Spinning Top Black", "ST", CANDLE, NEUTRAL, true),
    SPINNING_TOP_WHITE("spinning-top-white", "Spinning Top (weiß)", "Spinning Top White", "ST", CANDLE, NEUTRAL, true),
    THREE_BLACK_CROWS("three-black-crows", "Three Black Crows", "Three Black Crows", "3C", CANDLE, BEARISH, false),
    THREE_WHITE_SOLDIERS("three-white-soldiers", "Three White Soldiers", "Three White Soldiers", "3S", CANDLE, BULLISH, false),
    TRI_STAR_BEARISH("tri-star-bearish", "Tri-Star (bärisch)", "Tri-Star", "T3", CANDLE, BEARISH, false),
    TRI_STAR_BULLISH("tri-star-bullish", "Tri-Star (bullisch)", "Tri-Star", "T3", CANDLE, BULLISH, false),
    TWEEZER_BOTTOM("tweezer-bottom", "Tweezer Bottom", "Tweezer Bottom", "TwB", CANDLE, BULLISH, false),
    TWEEZER_TOP("tweezer-top", "Tweezer Top", "Tweezer Top", "TwT", CANDLE, BEARISH, false),
    UPSIDE_TASUKI_GAP("upside-tasuki-gap", "Upside Tasuki Gap", "Upside Tasuki Gap", "TG", CANDLE, BULLISH, false);

    private final String id;
    private final String label;
    private final String englishName;
    private final String code;
    private final PatternCategory category;
    private final PatternDirection direction;
    private final boolean frequent;

    PatternKind(String id, String label, String englishName, String code, PatternCategory category,
                PatternDirection direction, boolean frequent) {
        this.id = id;
        this.label = label;
        this.englishName = englishName;
        this.code = code;
        this.category = category;
        this.direction = direction;
        this.frequent = frequent;
    }

    /** Stable key for settings. */
    public String id() {
        return id;
    }

    /** Name shown to the user. */
    public String label() {
        return label;
    }

    /** The name the pattern has in the literature, for searching. */
    public String englishName() {
        return englishName;
    }

    /** One to three letters for the mark at the candle. */
    public String code() {
        return code;
    }

    public PatternCategory category() {
        return category;
    }

    /** Traditional reading of the shape; a description, no forecast. */
    public PatternDirection direction() {
        return direction;
    }

    /**
     * Single-candle shapes that occur on a large share of all candles (doji, spinning top, long
     * shadows, marubozu). They are part of the catalogue but not of the default selection.
     */
    public boolean frequent() {
        return frequent;
    }

    public static Optional<PatternKind> byId(String id) {
        for (PatternKind kind : values()) {
            if (kind.id.equals(id)) return Optional.of(kind);
        }
        return Optional.empty();
    }

    public static List<PatternKind> of(PatternCategory category) {
        List<PatternKind> kinds = new ArrayList<>();
        for (PatternKind kind : values()) {
            if (kind.category == category) kinds.add(kind);
        }
        return kinds;
    }

    /** What a new chart shows: every formation, the trend channel and the candle patterns that are not frequent. */
    public static List<PatternKind> defaults() {
        List<PatternKind> kinds = new ArrayList<>();
        for (PatternKind kind : values()) {
            if (!kind.frequent) kinds.add(kind);
        }
        return kinds;
    }

    /** Kinds whose German or English name or id contains the text; all for an empty text. */
    public static List<PatternKind> search(String text) {
        String needle = text == null ? "" : text.trim().toLowerCase(Locale.ROOT);
        List<PatternKind> kinds = new ArrayList<>();
        for (PatternKind kind : values()) {
            if (needle.isEmpty() || kind.label.toLowerCase(Locale.ROOT).contains(needle)
                    || kind.englishName.toLowerCase(Locale.ROOT).contains(needle) || kind.id.contains(needle)) kinds.add(kind);
        }
        return kinds;
    }
}
