package com.aresstack.aitrader.application.insider;

import java.time.LocalDate;

/** How far back somebody looks at what the insiders have done, counted by the day of a deal. */
public enum InsiderPeriod {
    MONTH("30 Tage", "30 Tagen", 30), QUARTER("90 Tage", "90 Tagen", 90), YEAR("1 Jahr", "einem Jahr", 365), ALL("Alles", "", 0);

    private final String label;
    private final String span;
    private final int days;

    InsiderPeriod(String label, String span, int days) {
        this.label = label;
        this.span = span;
        this.days = days;
    }

    public String label() {
        return label;
    }

    /** As it stands after "In", e.g. "90 Tagen"; empty for everything known. */
    public String span() {
        return span;
    }

    /** The first day; the beginning of time for everything known. */
    public LocalDate from(LocalDate today) {
        return days == 0 ? LocalDate.MIN : today.minusDays(days);
    }
}
