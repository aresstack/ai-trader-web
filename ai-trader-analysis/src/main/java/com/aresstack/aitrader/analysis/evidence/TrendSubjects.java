package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.util.ArrayList;
import java.util.List;

/**
 * The trends the charts put into words, at the day each of them begins: whether it was worth following them. A trend begins
 * once and again only after a close on the other side of its average, so a price that swings around the average for a day
 * does not count anew.
 */
public final class TrendSubjects implements SignalSource {
    TrendSubjects() {
    }

    /** The measured signal of a trend that goes up or down. */
    public static String of(TrendHorizon horizon, boolean upwards) {
        return EvidenceIds.indicator("trend-" + horizon.average(), upwards);
    }

    @Override public List<EvidenceSubject> subjects() {
        List<EvidenceSubject> subjects = new ArrayList<>();
        for (TrendHorizon horizon : TrendHorizon.values()) {
            String average = horizon.average() + "-Tage-Durchschnitt.";
            subjects.add(new EvidenceSubject(of(horizon, true), EvidenceFamily.INDICATOR, horizon.label() + " aufwärts", Expectation.HIGHER,
                    "Der Tagesschluss liegt zum ersten Mal wieder über dem steigenden " + average));
            subjects.add(new EvidenceSubject(of(horizon, false), EvidenceFamily.INDICATOR, horizon.label() + " abwärts", Expectation.LOWER,
                    "Der Tagesschluss liegt zum ersten Mal wieder unter dem fallenden " + average));
        }
        return subjects;
    }

    @Override public void find(PriceHistory prices, Sink sink) {
        double[] close = prices.closes();
        for (TrendHorizon horizon : TrendHorizon.values()) {
            int first = horizon.needed() - 1;
            if (close.length <= first) continue;
            byte[] trend = horizon.trends(close);
            double[] average = TrendHorizon.averages(close, horizon.average());
            // Where the known prices begin a trend may have been going on for long.
            boolean up = close[first] > average[first], down = close[first] < average[first];
            for (int i = first + 1; i < close.length; i++) {
                if (close[i] < average[i]) up = false;
                if (close[i] > average[i]) down = false;
                if (!up && trend[i] == Situation.Trend.UP.ordinal()) {
                    sink.at(of(horizon, true), i);
                    up = true;
                }
                if (!down && trend[i] == Situation.Trend.DOWN.ordinal()) {
                    sink.at(of(horizon, false), i);
                    down = true;
                }
            }
        }
    }
}
