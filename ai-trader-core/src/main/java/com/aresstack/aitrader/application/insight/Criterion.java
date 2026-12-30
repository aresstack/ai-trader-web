package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;

import java.util.List;
import java.util.function.Function;

/**
 * One observation that would refute a hypothesis, and what can be said about it by now.
 *
 * @param wording  as the user wrote it
 * @param measure  what is measured for it; null when it is free text
 * @param currency of the prices of its security; empty while none is known
 * @param course   the prices it was measured by; null when nothing was
 * @param met      the first day that fulfils it; null when none does
 */
public record Criterion(String wording, Threshold measure, String currency, PriceCourse course, PriceCourse.Point met) {
    public enum State {
        /** It has happened, so the hypothesis is refuted by its own measure. */
        MET,
        NOT_MET,
        /** It can be measured as soon as there is a close since the hypothesis was worded. */
        UNMEASURED,
        /** Free text: only the user can tell. */
        YOURS
    }

    /**
     * @param courses    the course of a security since the hypothesis was worded; null when there is none yet
     * @param currencies the currency its prices are in; null when it is not known
     */
    public static Criterion check(String wording, List<Hypothesis.Security> securities, Function<Hypothesis.Security, PriceCourse> courses, Function<Hypothesis.Security, String> currencies) {
        Threshold threshold = Threshold.parse(wording, securities).orElse(null);
        String known = threshold == null ? null : currencies.apply(threshold.security()), currency = known == null ? "" : known;
        PriceCourse course = threshold == null ? null : courses.apply(threshold.security());
        if (course == null) return new Criterion(wording, threshold, currency, null, null);
        // The price it started from was known when the hypothesis was worded, so it refutes nothing.
        PriceCourse.Point first = course.points().stream().skip(1).filter(point -> threshold.metBy(measured(threshold, course, point))).findFirst().orElse(null);
        return new Criterion(wording, threshold, currency, course, first);
    }

    public State state() {
        return measure == null ? State.YOURS : course == null ? State.UNMEASURED : met != null ? State.MET : State.NOT_MET;
    }

    /** Where the price or its change stands now; only for one that is measured. */
    public double now() {
        return measured(measure, course, course.end());
    }

    private static double measured(Threshold threshold, PriceCourse course, PriceCourse.Point point) {
        return threshold.measure() == Threshold.Measure.PRICE ? point.close().doubleValue() : course.change(point);
    }
}
