package com.aresstack.aitrader.application.python;

import java.time.Instant;
import java.util.Objects;

/**
 * A script that was run, with what it brought out.
 *
 * @param number under which it is kept and talked about
 * @param title  what it answers, in a few words
 * @param by     who wrote it: the advisor's name, or empty for the user
 * @param at     when it ran last
 */
public record Calculation(int number, String title, String code, String by, Instant at, PythonReport report) {
    public Calculation {
        title = title == null || title.isBlank() ? "Auswertung " + number : title.strip();
        Objects.requireNonNull(code, "code");
        by = by == null ? "" : by.strip();
        Objects.requireNonNull(at, "at");
        Objects.requireNonNull(report, "report");
    }
}
