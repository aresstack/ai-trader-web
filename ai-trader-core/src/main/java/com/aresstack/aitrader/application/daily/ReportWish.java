package com.aresstack.aitrader.application.daily;

import java.util.Objects;

/**
 * Which report somebody wants to have in front of them. It fits into one word, so that a line of the page "Heute" can
 * carry it as its {@code reference}.
 *
 * @param report id of the report; empty for the one that fits the moment, which is written first when nobody has written it yet
 * @param aloud  whether it is read aloud at once
 * @param fact   id of a statement to go to in it; empty for its beginning
 */
public record ReportWish(String report, boolean aloud, String fact) {
    /** The report that fits the moment, for reading. */
    public static final ReportWish NOW = new ReportWish("", false, "");
    /** The report that fits the moment, for listening. */
    public static final ReportWish LISTEN = new ReportWish("", true, "");
    private static final String READ = "read", ALOUD = "aloud", BETWEEN = "/";

    public ReportWish {
        Objects.requireNonNull(report, "report");
        Objects.requireNonNull(fact, "fact");
    }

    /** This wish as one word, e.g. "read/2026-03-03-073000-morgen/A1"; never empty. */
    public String reference() {
        return (aloud ? ALOUD : READ) + BETWEEN + report + BETWEEN + fact;
    }

    /** The wish behind such a word; whatever else it is means the report of now. */
    public static ReportWish of(String reference) {
        String[] parts = (reference == null ? "" : reference).split(BETWEEN, -1);
        return parts.length == 3 ? new ReportWish(parts[1], parts[0].equals(ALOUD), parts[2]) : NOW;
    }
}
