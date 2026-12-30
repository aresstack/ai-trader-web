package com.aresstack.aitrader.domain.briefing.daily;

import java.util.Objects;

/**
 * Where the program shows more about a statement: a window and what to open in it.
 *
 * @param window which window
 * @param what   what to show there: name or ISIN of a security, or the code of a country; empty for the window alone
 */
public record DailyPlace(Window window, String what) {
    /** The windows a report points to, whatever they are called in the program. */
    public enum Window { CHART, WORLD, CALENDAR, NEWS, DEPOT, IDEAS, WARRANT }

    public DailyPlace {
        Objects.requireNonNull(window, "window");
        what = what == null ? "" : what.strip();
    }

    public static DailyPlace of(Window window) {
        return new DailyPlace(window, "");
    }
}
