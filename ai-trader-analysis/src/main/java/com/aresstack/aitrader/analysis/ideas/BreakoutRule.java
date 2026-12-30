package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.Candidate;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PriceLevels;
import com.aresstack.aitrader.domain.ideas.ReasonOrigin;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * The first close above a high that has held for weeks. The stop lies just below that high, because a price that
 * falls back under it has not broken out; the target is the height of the range below.
 */
final class BreakoutRule implements ChartRule {
    private static final int WINDOW = 60;
    /** A high younger than this has not stopped anybody yet. */
    private static final int HELD = 12;
    private static final double LEAST_HEIGHT = 4;
    private static final double MOST_HEIGHT = 35;
    /** How close below the mark a price is worth watching, in percent. */
    private static final double NEAR = 3;

    /** @param tests how often the price came close to the high without closing above it */
    private record Range(int high, int low, double top, double bottom, int tests) {
        double height() {
            return top - bottom;
        }
    }

    @Override public String id() {
        return "breakout";
    }

    @Override public String name() {
        return "Ausbruch über ein Hoch, das wochenlang hielt";
    }

    @Override public List<Signal> signals(Course course) {
        List<Signal> found = new ArrayList<>();
        for (int i = WINDOW + 1; i < course.size(); i++) {
            if (course.close[i] <= course.close[i - 1]) continue;
            Range range = range(course, i - 1);
            if (range == null || course.close[i] <= range.top() || course.close[i - 1] > range.top() || !carried(course, i)) continue;
            double volume = course.relativeVolume(i);
            if (!Double.isNaN(volume) && volume < 1.2) continue;
            double stop = range.top() - 1.5 * course.atr[i], target = range.top() + range.height();
            if (stop <= 0 || course.close[i] >= target) continue;
            found.add(new Signal(i, stop, target, Horizon.WEEKS, range.high(), range));
        }
        return found;
    }

    /** The range the price has been in up to a day; {@code null} when its high is too young or its height unusable. */
    private static Range range(Course course, int until) {
        if (until < WINDOW) return null;
        int high = course.highest(until - WINDOW + 1, until);
        if (until - high < HELD) return null;
        int low = course.lowest(high, until);
        double top = course.high[high], bottom = course.low[low];
        double height = (1 - bottom / top) * 100;
        if (height < LEAST_HEIGHT || height > MOST_HEIGHT) return null;
        int tests = 0;
        // The days right after the high still belong to it; a new attempt comes from below.
        boolean away = false;
        for (int i = high + 1; i <= until; i++) {
            boolean near = course.high[i] >= top * 0.985;
            if (near && away) tests++;
            away = away ? !near : course.high[i] < top * 0.96;
        }
        return new Range(high, low, top, bottom, tests);
    }

    /** Whether the surrounding trend does not speak against a breakout. */
    private static boolean carried(Course course, int index) {
        if (Double.isNaN(course.sma50[index]) || course.close[index] < course.sma50[index]) return false;
        return Double.isNaN(course.sma200[index]) || course.close[index] > course.sma200[index];
    }

    @Override public void explain(Course course, Signal signal, IdeaSecurity security, Candidate.Builder idea, LocalDate today) {
        Range range = (Range) signal.detail();
        int i = signal.index();
        String currency = security.currency();
        double volume = course.relativeVolume(i);
        int weeks = Math.max(2, Math.round((i - range.high()) / 5f));
        int points = 22 + Math.min(6, 3 * range.tests()) + (volume >= 1.8 ? 4 : 0);
        idea.because(new IdeaReason("breakout", ReasonOrigin.CHART, "Zum ersten Mal seit " + weeks + " Wochen über " + IdeaText.price(range.top(), currency)
                + " geschlossen" + (range.tests() > 0 ? ", " + (range.tests() == 1 ? "ein Anlauf war" : range.tests() + " Anläufe waren") + " vorher gescheitert" : "") + ".",
                "Tageskurse: Hoch vom " + IdeaText.day(course.day(range.high()), today) + ", Schluss " + IdeaText.price(course.close[i], currency)
                        + " am " + IdeaText.day(course.day(i), today), points));
        if (volume >= 1.5) {
            idea.because(new IdeaReason("breakout", ReasonOrigin.CHART, "Beim Ausbruch wurde " + IdeaText.number(volume, 1) + "-mal so viel gehandelt wie üblich.",
                    "Tagesumsatz am " + IdeaText.day(course.day(i), today) + " gegen den Schnitt von 50 Handelstagen", 6));
        }
        if (Double.isNaN(volume)) {
            idea.but(new IdeaReason("breakout", ReasonOrigin.CHART, "Wie viel dabei gehandelt wurde, ist nicht bekannt.",
                    "Tageskurse ohne Umsatz des Heimatmarkts", 3));
        }
        idea.lapses("Schließt die Aktie wieder unter " + IdeaText.price(range.top(), currency) + ", war es kein Ausbruch.");
    }

    @Override public Optional<Candidate> waiting(Course course, IdeaSecurity security, LocalDate today) {
        int i = course.last();
        if (i <= WINDOW || !carried(course, i)) return Optional.empty();
        Range range = range(course, i);
        if (range == null || course.close[i] > range.top() || course.close[i] < range.top() * (1 - NEAR / 100)) return Optional.empty();
        double stop = range.top() - 1.5 * course.atr[i], target = range.top() + range.height();
        if (stop <= 0) return Optional.empty();
        PriceLevels levels = PriceLevels.of(range.top(), stop, target);
        if (levels.ratio() < RuleReplay.RATIO) return Optional.empty();
        int weeks = Math.max(2, Math.round((i - range.high()) / 5f));
        String currency = security.currency();
        return Optional.of(Candidate.watch("breakout", security, IdeaDirection.RISING, Horizon.WEEKS,
                        new Candidate.Condition(true, PriceLevels.price(range.top()), true)).levels(levels)
                .because(new IdeaReason("breakout", ReasonOrigin.CHART, "Seit " + weeks + " Wochen kommt die Aktie nicht über " + IdeaText.price(range.top(), currency)
                        + " hinaus" + (range.tests() > 1 ? ", " + range.tests() + " Anläufe sind gescheitert" : "") + ". Ein Schluss darüber wäre ein Ausbruch.",
                        "Tageskurse: Hoch vom " + IdeaText.day(course.day(range.high()), today) + ", letzter Schluss "
                                + IdeaText.price(course.close[i], currency), 16 + Math.min(6, 3 * range.tests()))).build());
    }
}
