package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * A share in an upward trend has fallen clearly from its last high and closes above the previous day's high for the
 * first time. The stop lies just below the low of the setback, the target is the old high.
 */
final class PullbackRule implements ChartRule {
    /** The old high lies at most this many days back. */
    private static final int WINDOW = 60;
    /** The low is at most this many days old: a recovery that has been running for a week is no longer a setback. */
    private static final int FRESH = 3;
    private static final double LEAST_FALL = 5;
    private static final double DEEPEST_FALL = 30;

    private record Setback(int peak, int trough, double fall) {
    }

    @Override public String id() {
        return "pullback";
    }

    @Override public String name() {
        return "Rücksetzer im Aufwärtstrend";
    }

    @Override public List<Signal> signals(Course course) {
        List<Signal> found = new ArrayList<>();
        for (int i = Course.LONG + Course.TREND; i < course.size(); i++) {
            if (!course.uptrend(i) || course.close[i] <= course.high[i - 1] || course.close[i] <= course.open[i]) continue;
            Setback setback = setback(course, i);
            if (setback == null || i - setback.trough() > FRESH) continue;
            double stop = course.low[setback.trough()] - 0.25 * course.atr[i];
            double target = course.high[setback.peak()];
            if (stop <= 0 || course.close[i] >= target) continue;
            found.add(new Signal(i, stop, target, Horizon.WEEKS, setback.peak(), setback));
        }
        return found;
    }

    private static Setback setback(Course course, int index) {
        int peak = course.highest(index - WINDOW, index - 2);
        if (peak >= index - 2) return null;
        int trough = course.lowest(peak + 1, index);
        double fall = (1 - course.low[trough] / course.high[peak]) * 100;
        return fall < Math.max(LEAST_FALL, 2.5 * course.atrPercent(index)) || fall > DEEPEST_FALL ? null : new Setback(peak, trough, fall);
    }

    @Override public void explain(Course course, Signal signal, IdeaSecurity security, Candidate.Builder idea, LocalDate today) {
        Setback setback = (Setback) signal.detail();
        int i = signal.index();
        String currency = security.currency();
        double low = course.low[setback.trough()];
        String support = support(course, setback.trough());
        double volume = course.relativeVolume(i);
        int points = 24;
        if (!support.isEmpty()) points += 4;
        if (volume >= 1.3) points += 3;
        if (minimum(course.rsi, setback.trough(), i) < 35) points += 3;
        idea.because(new IdeaReason("pullback", ReasonOrigin.CHART, "Im Aufwärtstrend um " + IdeaText.share(setback.fall()) + " vom Hoch bei "
                + IdeaText.price(course.high[setback.peak()], currency) + " zurückgefallen und jetzt wieder nach oben gedreht" + support + ".",
                "Tageskurse: Hoch am " + IdeaText.day(course.day(setback.peak()), today) + ", Tief bei " + IdeaText.price(low, currency) + " am "
                        + IdeaText.day(course.day(setback.trough()), today) + ", Schluss über dem Hoch des Vortags am " + IdeaText.day(course.day(i), today),
                points));
        if (volume >= 1.3) {
            idea.because(new IdeaReason("pullback", ReasonOrigin.CHART, "Der Anstieg kam mit " + IdeaText.number(volume, 1) + "-mal so viel Umsatz wie üblich.",
                    "Tagesumsatz am " + IdeaText.day(course.day(i), today) + " gegen den Schnitt von 50 Handelstagen", 6));
        }
        if (setback.fall() >= 18) {
            idea.but(new IdeaReason("pullback", ReasonOrigin.CHART, "Der Rückgang war mit " + IdeaText.share(setback.fall()) + " kräftig, so etwas hat oft einen Grund.",
                    "Tageskurse seit " + IdeaText.day(course.day(setback.peak()), today), 6));
        }
        if (course.close[i] < course.sma50[i]) {
            idea.but(new IdeaReason("pullback", ReasonOrigin.CHART, "Der Kurs steht noch unter seinem Schnitt der letzten 50 Tage bei "
                    + IdeaText.price(course.sma50[i], currency) + ".", "Tageskurse bis " + IdeaText.day(course.day(i), today), 4));
        }
        idea.lapses("Schließt die Aktie unter dem Tief von " + IdeaText.price(low, currency) + ", ist der Rücksetzer noch nicht zu Ende.");
    }

    /** Which well-watched line the setback stopped at; empty when none was near. */
    private static String support(Course course, int trough) {
        double reach = 0.5 * course.atr[trough];
        if (Math.abs(course.low[trough] - course.sma200[trough]) <= reach) return ", und zwar an der 200-Tage-Linie";
        if (Math.abs(course.low[trough] - course.sma50[trough]) <= reach) return ", und zwar an der 50-Tage-Linie";
        return "";
    }

    private static double minimum(double[] values, int from, int to) {
        double least = Double.MAX_VALUE;
        for (int i = from; i <= to; i++) least = Math.min(least, values[i]);
        return least;
    }
}
