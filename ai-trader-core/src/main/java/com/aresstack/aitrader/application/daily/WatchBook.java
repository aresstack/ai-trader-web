package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.WatchOutcome;
import com.aresstack.aitrader.domain.briefing.daily.WatchPoint;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which points of earlier reports a report has to look at again. What was said first counts: a report written
 * again at noon must not get to correct what the morning expected.
 *
 * @param due     points nobody has looked up yet, or for which there was no result so far
 * @param settled outcomes the reports of the week have already found
 */
record WatchBook(List<WatchPoint> due, List<WatchOutcome> settled) {
    private static final WatchBook EMPTY = new WatchBook(List.of(), List.of());

    /** What a point is about; two reports that name the same date or price of a day mean one point. */
    private record Matter(WatchPoint.Kind kind, String key, LocalDate day) {
        static Matter of(WatchPoint point) {
            // Up and down are two answers to one question.
            WatchPoint.Kind kind = point.kind() == WatchPoint.Kind.MARKET_DOWN ? WatchPoint.Kind.MARKET_UP : point.kind();
            return new Matter(kind, point.key(), point.day());
        }
    }

    static WatchBook of(DailyKind kind, LocalDate today, DailyReportStore store) {
        return switch (kind) {
            case MORNING, BEFORE_NEW_YORK -> EMPTY;
            // The evening before and the weekend before a holiday name points for today too.
            case EVENING -> new WatchBook(List.copyOf(points(store, today, today).values()), List.of());
            case WEEK -> week(store, today);
        };
    }

    private static WatchBook week(DailyReportStore store, LocalDate today) {
        LocalDate monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Map<Matter, WatchPoint> points = points(store, monday, today);
        Map<Matter, WatchOutcome> outcomes = new LinkedHashMap<>();
        for (DailyReport report : store.list(DailyReportStore.Query.between(monday, today)).reversed()) {
            for (WatchOutcome outcome : report.outcomes()) {
                if (outcome.state() != WatchOutcome.State.OPEN && !outcome.point().day().isBefore(monday)) outcomes.put(Matter.of(outcome.point()), outcome);
            }
        }
        // A figure stays in the calendar; how a market or a price stood on Tuesday cannot be read on Saturday.
        List<WatchPoint> due = points.entrySet().stream().filter(entry -> !outcomes.containsKey(entry.getKey()))
                .map(Map.Entry::getValue).filter(point -> point.kind() == WatchPoint.Kind.RELEASE || point.kind() == WatchPoint.Kind.RESULTS).toList();
        return new WatchBook(due, outcomes.values().stream().sorted(Comparator.comparing(outcome -> outcome.point().day())).toList());
    }

    /** The points of all reports about the days between the two, the first word on each matter. */
    private static Map<Matter, WatchPoint> points(DailyReportStore store, LocalDate first, LocalDate last) {
        Map<Matter, WatchPoint> points = new LinkedHashMap<>();
        for (DailyReport report : store.list(DailyReportStore.Query.between(first.minusDays(10), last)).reversed()) {
            for (WatchPoint point : report.watch()) {
                if (!point.day().isBefore(first) && !point.day().isAfter(last)) points.putIfAbsent(Matter.of(point), point);
            }
        }
        return points;
    }
}
