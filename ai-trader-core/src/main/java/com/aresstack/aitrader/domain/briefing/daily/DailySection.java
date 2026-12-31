package com.aresstack.aitrader.domain.briefing.daily;

import java.time.LocalDate;
import java.util.List;

/**
 * The parts of a report in the order they are read. Each part has the advisor whose field it is, so the
 * voices take turns when the report is read aloud.
 */
public enum DailySection {
    /** The markets in three sentences. */
    MARKETS("Marktlage", "handel"),
    /** The securities in the depot and on the watchlists. */
    MINE("Meine Werte", "forschung"),
    /** World affairs and what they mean for industries. */
    WORLD("Weltlage und Politik", "politik"),
    /** What became of the points an earlier report named. */
    REVIEW("Was eingetreten ist", "handel"),
    /** What is due next. */
    DATES("Termine", "forschung"),
    /** What the program would keep an eye on. */
    WATCH("Worauf ich heute achten würde", "handel");

    private final String title;
    private final String advisor;

    DailySection(String title, String advisor) {
        this.title = title;
        this.advisor = advisor;
    }

    /** Id of the advisor who writes and reads this part. */
    public String advisor() {
        return advisor;
    }

    /** The heading in a report of this kind: in the evening the outlook is about the next day of trading, on a Friday the Monday. */
    public String title(DailyKind kind) {
        return switch (this) {
            case WATCH -> kind == DailyKind.EVENING ? "Worauf ich als Nächstes achten würde"
                    : kind == DailyKind.WEEK ? "Worauf ich nächste Woche achten würde" : title;
            case REVIEW -> kind == DailyKind.WEEK ? "Was aus der Woche wurde" : title;
            default -> title;
        };
    }

    /**
     * The same for a certain report: on a holiday the morning looks ahead to the next day of trading like an evening does.
     *
     * @param day    the day the report is about
     * @param points what it says to keep an eye on
     */
    public String title(DailyKind kind, LocalDate day, List<WatchPoint> points) {
        boolean later = !points.isEmpty() && points.stream().allMatch(point -> point.day().isAfter(day));
        return title(later && kind != DailyKind.WEEK ? DailyKind.EVENING : kind);
    }

    /** The mark by which a language model names the part in its answer, e.g. "MARKTLAGE". */
    public String mark() {
        return switch (this) {
            case MARKETS -> "MARKTLAGE";
            case MINE -> "MEINE WERTE";
            case WORLD -> "WELTLAGE";
            case REVIEW -> "RÜCKBLICK";
            case DATES -> "TERMINE";
            case WATCH -> "AUSBLICK";
        };
    }
}
