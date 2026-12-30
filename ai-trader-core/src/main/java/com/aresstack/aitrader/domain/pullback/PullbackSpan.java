package com.aresstack.aitrader.domain.pullback;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** How far back a fall is measured. */
public enum PullbackSpan {
    /** The newest trading day against the close before it. */
    TODAY("today", "heute", "heute", 1, -3),
    THREE_DAYS("3d", "3 Tage", "in 3 Tagen", 3, -5),
    WEEK("1w", "1 Woche", "in einer Woche", 5, -6),
    MONTH("1m", "1 Monat", "in einem Monat", 21, -9),
    /** From the highest close of the last 52 weeks to now. */
    HIGH("high", "seit dem 52-Wochen-Hoch", "seit dem 52-Wochen-Hoch", 0, -12);

    /** Trading days of 52 weeks. */
    public static final int YEAR = 252;

    private final String id;
    private final String label;
    private final String phrase;
    private final int sessions;
    /** Change in percent from which on a stock has fallen noticeably over this span. */
    private final double notable;

    PullbackSpan(String id, String label, String phrase, int sessions, double notable) {
        this.id = id;
        this.label = label;
        this.phrase = phrase;
        this.sessions = sessions;
        this.notable = notable;
    }

    /** Stable key for settings and tools. */
    public String id() {
        return id;
    }

    /** Name in a list of choices. */
    public String label() {
        return label;
    }

    /** As it follows a figure: "−8,4 % in einer Woche". */
    public String phrase() {
        return phrase;
    }

    /** Trading days between the start of the fall and now; 0 for {@link #HIGH}, whose start is looked for. */
    public int sessions() {
        return sessions;
    }

    /** Whether a price moves by this much every other time anyway, so that there is nothing to explain. */
    public boolean slight(double percent) {
        return percent > notable / 3;
    }

    /**
     * Whether a fall comes before others: it is well beyond the usual up and down, even if not yet {@link #notable(double)}.
     * Of a smaller one there is not much to say, and what became of similar ones says nothing either.
     */
    public boolean clear(double percent) {
        return percent * 3 <= notable * 2;
    }

    /** Whether a stock has fallen noticeably, i.e. by more than it does every other week. */
    public boolean notable(double percent) {
        return percent <= notable;
    }

    /**
     * The span somebody means who asks why a stock has fallen without saying since when: the shortest one over
     * which it lost more than it does every other week; today when there is none.
     */
    public static PullbackSpan notable(Map<PullbackSpan, Double> changes) {
        for (PullbackSpan span : values()) if (span.notable(changes.getOrDefault(span, 0.0))) return span;
        return TODAY;
    }

    /** The span with this id or label, however it is written; empty when nothing fits. */
    public static Optional<PullbackSpan> of(String text) {
        String wanted = text == null ? "" : text.strip().toLowerCase(Locale.ROOT);
        for (PullbackSpan span : values()) {
            if (span.id.equals(wanted) || span.label.toLowerCase(Locale.ROOT).equals(wanted) || span.phrase.toLowerCase(Locale.ROOT).equals(wanted)) {
                return Optional.of(span);
            }
        }
        return switch (wanted) {
            case "1d", "tag", "1 tag", "day" -> Optional.of(TODAY);
            case "drei tage", "3 days", "3t" -> Optional.of(THREE_DAYS);
            case "woche", "eine woche", "week", "5d" -> Optional.of(WEEK);
            case "monat", "ein monat", "month" -> Optional.of(MONTH);
            case "hoch", "52-wochen-hoch", "52w", "year high", "jahreshoch" -> Optional.of(HIGH);
            default -> Optional.empty();
        };
    }
}
