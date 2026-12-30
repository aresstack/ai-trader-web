package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.analysis.research.screener.StockFacts;

import java.util.Locale;
import java.util.Optional;

/** The stretches of time over which sectors and shares are compared, ending with the market's newest trading day. */
public enum Period {
    DAY("1 Tag", "Tag", 1),
    WEEK("1 Woche", "Woche", StockFacts.WEEK),
    MONTH("1 Monat", "Monat", StockFacts.MONTH),
    QUARTER("3 Monate", "3 Monate", StockFacts.QUARTER);

    private final String label;
    private final String title;
    private final int sessions;

    Period(String label, String title, int sessions) {
        this.label = label;
        this.title = title;
        this.sessions = sessions;
    }

    /** As it is chosen from a list, e.g. "1 Woche". */
    public String label() {
        return label;
    }

    /** As the title of a column, e.g. "Woche". */
    public String title() {
        return title;
    }

    /** How many trading days it covers. */
    public int sessions() {
        return sessions;
    }

    /** By its name, label or title, in any case. */
    public static Optional<Period> of(String text) {
        if (text == null) return Optional.empty();
        String asked = text.strip().toLowerCase(Locale.GERMAN);
        for (Period period : values()) {
            if (period.name().toLowerCase(Locale.ROOT).equals(asked) || period.label.toLowerCase(Locale.GERMAN).equals(asked)
                    || period.title.toLowerCase(Locale.GERMAN).equals(asked)) return Optional.of(period);
        }
        return Optional.empty();
    }
}
