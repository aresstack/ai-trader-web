package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;

/**
 * The courses of several funds over the same days, each in percent since the first of them. They begin together: where one of the
 * funds is younger than the span, all begin with it, otherwise the lines would compare different times.
 *
 * @param days     the trading days of any of the funds, oldest first
 * @param percent  for every fund one value per day; NaN for a fund without prices
 * @param youngest position of the fund that shortened the span; -1 when all reach back far enough
 */
public record FundLines(LocalDate[] days, double[][] percent, int youngest) {
    public static final FundLines NONE = new FundLines(new LocalDate[0], new double[0][], -1);

    public static FundLines of(List<FundCourse> courses, Span span) {
        LocalDate last = courses.stream().filter(course -> !course.isEmpty()).map(FundCourse::last).max(LocalDate::compareTo).orElse(null);
        if (last == null) return NONE;
        LocalDate wanted = span.before(last), start = null;
        int youngest = -1;
        for (int i = 0; i < courses.size(); i++) {
            FundCourse course = courses.get(i);
            if (course.isEmpty()) continue;
            int at = course.on(wanted);
            LocalDate own = at >= 0 ? wanted : course.first();
            if (start != null && !own.isAfter(start)) continue;
            start = own;
            // A few days are a holiday, not the age of a fund.
            youngest = own.isAfter(wanted.plusDays(5)) ? i : -1;
        }
        LocalDate from = start;
        TreeSet<LocalDate> all = new TreeSet<>();
        for (FundCourse course : courses) {
            if (course.isEmpty()) continue;
            // The day everything is measured from is the last one with a price on or before the start.
            int at = Math.max(0, course.on(from));
            for (int i = at; i < course.size(); i++) all.add(course.day(i).isBefore(from) ? from : course.day(i));
        }
        LocalDate[] days = all.toArray(LocalDate[]::new);
        double[][] percent = new double[courses.size()][days.length];
        for (int i = 0; i < percent.length; i++) {
            FundCourse course = courses.get(i);
            if (course.isEmpty()) {
                Arrays.fill(percent[i], Double.NaN);
                continue;
            }
            double base = course.close(Math.max(0, course.on(from)));
            for (int d = 0; d < days.length; d++) percent[i][d] = (course.close(Math.max(0, course.on(days[d]))) / base - 1) * 100;
        }
        return new FundLines(days, percent, youngest);
    }

    public boolean isEmpty() {
        return days.length < 2;
    }

    /** Position of the day next to the given one. */
    public int nearest(LocalDate day) {
        int found = Arrays.binarySearch(days, day);
        return found >= 0 ? found : Math.min(days.length - 1, -found - 1);
    }
}
