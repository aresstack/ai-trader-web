package com.aresstack.aitrader.domain.pullback;

import java.util.Locale;
import java.util.Optional;

/** How far back a fall is measured. */
public enum PullbackSpan {
    /** The newest trading day against the close before it. */
    TODAY("today", "heute", "heute", 1),
    THREE_DAYS("3d", "3 Tage", "in 3 Tagen", 3),
    WEEK("1w", "1 Woche", "in einer Woche", 5),
    MONTH("1m", "1 Monat", "in einem Monat", 21),
    /** From the highest close of the last 52 weeks to now. */
    HIGH("high", "seit dem 52-Wochen-Hoch", "seit dem 52-Wochen-Hoch", 0);

    /** Trading days of 52 weeks. */
    public static final int YEAR = 252;

    private final String id;
    private final String label;
    private final String phrase;
    private final int sessions;

    PullbackSpan(String id, String label, String phrase, int sessions) {
        this.id = id;
        this.label = label;
        this.phrase = phrase;
        this.sessions = sessions;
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
