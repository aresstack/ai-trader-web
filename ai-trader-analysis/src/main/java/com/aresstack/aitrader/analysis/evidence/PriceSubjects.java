package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.util.List;

/**
 * Setbacks in the price, the occasions a buyer of fallen shares looks for, and a few moments that can
 * be read off price and volume alone. A condition that can last for days counts on its first day only
 * and again once the price has clearly left it in between.
 */
final class PriceSubjects implements SignalSource {
    /** Trading days of a year, for its high and low. */
    private static final int YEAR = 250;

    private static final String DAY_LOSS_3 = EvidenceIds.pullback("day-loss-3");
    private static final String DAY_LOSS_5 = EvidenceIds.pullback("day-loss-5");
    private static final String DAY_LOSS_8 = EvidenceIds.pullback("day-loss-8");
    private static final String GAP_DOWN = EvidenceIds.pullback("gap-down-5");
    private static final String WEEK_LOSS = EvidenceIds.pullback("week-loss-10");
    private static final String BELOW_HIGH_10 = EvidenceIds.pullback("below-high-10");
    private static final String BELOW_HIGH_20 = EvidenceIds.pullback("below-high-20");
    private static final String BELOW_HIGH_30 = EvidenceIds.pullback("below-high-30");
    private static final String DOWN_DAYS = EvidenceIds.pullback("down-days-5");
    private static final String DIP_IN_UPTREND = EvidenceIds.pullback("dip-in-uptrend");
    private static final String TOUCH_50 = EvidenceIds.pullback("back-to-average-50");
    private static final String TOUCH_200 = EvidenceIds.pullback("back-to-average-200");
    private static final String SELL_OFF = EvidenceIds.pullback("sell-off");
    private static final String FIRST_RECOVERY = EvidenceIds.pullback("first-recovery");
    private static final String YEAR_LOW = EvidenceIds.pullback("year-low");
    private static final String YEAR_HIGH = EvidenceIds.indicator("year-extreme", true);
    private static final String VOLUME_UP = EvidenceIds.indicator("volume-peak", true);
    private static final String VOLUME_DOWN = EvidenceIds.indicator("volume-peak", false);

    private final IndicatorEngine engine;

    PriceSubjects(IndicatorEngine engine) {
        this.engine = engine;
    }

    @Override public List<EvidenceSubject> subjects() {
        return List.of(
                pullback(DAY_LOSS_3, "Tagesverlust von mindestens 3 %", "Der Tagesschluss liegt mindestens 3 % unter dem des Vortags."),
                pullback(DAY_LOSS_5, "Tagesverlust von mindestens 5 %", "Der Tagesschluss liegt mindestens 5 % unter dem des Vortags."),
                pullback(DAY_LOSS_8, "Tagesverlust von mindestens 8 %", "Der Tagesschluss liegt mindestens 8 % unter dem des Vortags."),
                pullback(GAP_DOWN, "Kurssturz zur Eröffnung", "Der Eröffnungskurs liegt mindestens 5 % unter dem Schluss des Vortags."),
                pullback(WEEK_LOSS, "In fünf Tagen mindestens 10 % gefallen", "Der Tagesschluss liegt zum ersten Mal mindestens 10 % unter dem von vor fünf Handelstagen."),
                pullback(DOWN_DAYS, "Fünf Verlusttage in Folge", "Der fünfte Tagesschluss in Folge liegt unter dem des jeweiligen Vortags."),
                pullback(BELOW_HIGH_10, "10 % unter dem Jahreshoch", "Der Tagesschluss liegt zum ersten Mal mindestens 10 % unter dem höchsten der letzten 250 Handelstage."),
                pullback(BELOW_HIGH_20, "20 % unter dem Jahreshoch", "Der Tagesschluss liegt zum ersten Mal mindestens 20 % unter dem höchsten der letzten 250 Handelstage."),
                pullback(BELOW_HIGH_30, "30 % unter dem Jahreshoch", "Der Tagesschluss liegt zum ersten Mal mindestens 30 % unter dem höchsten der letzten 250 Handelstage."),
                pullback(DIP_IN_UPTREND, "Rücksetzer im Aufwärtstrend mit RSI unter 40",
                        "Der Kurs liegt über dem steigenden 200-Tage-Durchschnitt, der RSI unter 40, und der Tag brachte mindestens 2 % Verlust."),
                pullback(TOUCH_50, "Rücklauf an den 50-Tage-Durchschnitt",
                        "Im Aufwärtstrend erreicht das Tagestief den 50-Tage-Durchschnitt, der Schluss hält sich darüber."),
                pullback(TOUCH_200, "Rücklauf an den 200-Tage-Durchschnitt",
                        "Im Aufwärtstrend erreicht das Tagestief den 200-Tage-Durchschnitt, der Schluss hält sich darüber."),
                pullback(SELL_OFF, "Ausverkauf mit hohem Umsatz", "Mindestens 4 % Tagesverlust bei mehr als dem Zweieinhalbfachen des üblichen Umsatzes."),
                pullback(FIRST_RECOVERY, "Erste Erholung nach 10 % Rückgang",
                        "Nach einem Rückgang von mindestens 10 % in fünf Tagen liegt der Tagesschluss zum ersten Mal über dem Hoch des Vortags."),
                new EvidenceSubject(YEAR_LOW, EvidenceFamily.PULLBACK, "Neues Jahrestief", Expectation.LOWER,
                        "Der Tagesschluss ist der tiefste der letzten 250 Handelstage, zum ersten Mal seit mindestens 20 Tagen."),
                new EvidenceSubject(YEAR_HIGH, EvidenceFamily.INDICATOR, "Neues Jahreshoch", Expectation.HIGHER,
                        "Der Tagesschluss ist der höchste der letzten 250 Handelstage, zum ersten Mal seit mindestens 20 Tagen."),
                new EvidenceSubject(VOLUME_UP, EvidenceFamily.INDICATOR, "Umsatzspitze an einem Gewinntag", Expectation.HIGHER,
                        "Mehr als das Dreifache des üblichen Umsatzes bei steigendem Kurs."),
                new EvidenceSubject(VOLUME_DOWN, EvidenceFamily.INDICATOR, "Umsatzspitze an einem Verlusttag", Expectation.LOWER,
                        "Mehr als das Dreifache des üblichen Umsatzes bei fallendem Kurs."));
    }

    private static EvidenceSubject pullback(String id, String label, String rule) {
        return new EvidenceSubject(id, EvidenceFamily.PULLBACK, label, Expectation.HIGHER, rule);
    }

    /** A condition that counts when it begins and not again before the price has left it. */
    private static final class Latch {
        private boolean closed;

        boolean begins(boolean holds, boolean left) {
            if (closed && left) closed = false;
            if (closed || !holds) return false;
            closed = true;
            return true;
        }
    }

    @Override public void find(PriceHistory prices, Sink sink) {
        int n = prices.size();
        if (n < 2) return;
        double[] close = prices.closes();
        double[] average50 = TrendState.average(close, 50);
        double[] average200 = TrendState.average(close, TrendState.AVERAGE);
        byte[] trend = TrendState.of(close);
        double[] rsi = engine.compute(IndicatorSpec.of(IndicatorType.RSI), prices.candles()).line("value")
                .map(line -> line.values()).orElse(new double[n]);
        double[] volume = usualVolume(prices);
        Latch week = new Latch(), high10 = new Latch(), high20 = new Latch(), high30 = new Latch();
        int downDays = 0;
        int lastLow = -YEAR, lastHigh = -YEAR;
        int fallenAt = -YEAR;
        int above50 = -YEAR, above200 = -YEAR;
        for (int i = 1; i < n; i++) {
            double day = close[i] / close[i - 1] - 1;
            if (day <= -0.03) sink.at(DAY_LOSS_3, i);
            if (day <= -0.05) sink.at(DAY_LOSS_5, i);
            if (day <= -0.08) sink.at(DAY_LOSS_8, i);
            if (prices.open(i) / close[i - 1] - 1 <= -0.05) sink.at(GAP_DOWN, i);

            downDays = day < 0 ? downDays + 1 : 0;
            if (downDays == 5) sink.at(DOWN_DAYS, i);

            if (i >= 5) {
                double fiveDays = close[i] / close[i - 5] - 1;
                if (week.begins(fiveDays <= -0.10, fiveDays > -0.05)) {
                    sink.at(WEEK_LOSS, i);
                    fallenAt = i;
                }
            }
            if (fallenAt >= 0 && i > fallenAt && i - fallenAt <= 20 && close[i] > prices.high(i - 1)) {
                sink.at(FIRST_RECOVERY, i);
                fallenAt = -YEAR;
            }

            if (i >= YEAR) {
                double highest = 0, lowest = Double.MAX_VALUE;
                for (int k = i - YEAR; k < i; k++) {
                    highest = Math.max(highest, close[k]);
                    lowest = Math.min(lowest, close[k]);
                }
                double below = 1 - close[i] / Math.max(highest, close[i]);
                if (high10.begins(below >= 0.10, below < 0.05)) sink.at(BELOW_HIGH_10, i);
                if (high20.begins(below >= 0.20, below < 0.10)) sink.at(BELOW_HIGH_20, i);
                if (high30.begins(below >= 0.30, below < 0.15)) sink.at(BELOW_HIGH_30, i);
                if (close[i] < lowest) {
                    if (i - lastLow >= 20) sink.at(YEAR_LOW, i);
                    lastLow = i;
                }
                if (close[i] > highest) {
                    if (i - lastHigh >= 20) sink.at(YEAR_HIGH, i);
                    lastHigh = i;
                }
            }

            boolean uptrend = trend[i] == Situation.Trend.UP.ordinal();
            if (uptrend && day <= -0.02 && rsi[i] < 40) sink.at(DIP_IN_UPTREND, i);
            // Coming back needs a price that was clearly away from the average shortly before.
            if (close[i] > 1.04 * average50[i]) above50 = i;
            if (close[i] > 1.06 * average200[i]) above200 = i;
            if (uptrend && i - above50 <= 20 && prices.low(i) <= average50[i] && close[i] >= average50[i]) {
                sink.at(TOUCH_50, i);
                above50 = -YEAR;
            }
            if (uptrend && i - above200 <= 40 && prices.low(i) <= average200[i] && close[i] >= average200[i]) {
                sink.at(TOUCH_200, i);
                above200 = -YEAR;
            }

            if (volume[i] > 0 && prices.volume(i) > 0) {
                double times = prices.volume(i) / volume[i];
                if (day <= -0.04 && times > 2.5) sink.at(SELL_OFF, i);
                if (times > 3 && day > 0) sink.at(VOLUME_UP, i);
                if (times > 3 && day < 0) sink.at(VOLUME_DOWN, i);
            }
        }
    }

    /** Average volume of the 20 days before each day; 0 where the source does not state enough. */
    private static double[] usualVolume(PriceHistory prices) {
        double[] usual = new double[prices.size()];
        for (int i = 20; i < usual.length; i++) {
            double sum = 0;
            int known = 0;
            for (int k = i - 20; k < i; k++) {
                if (!(prices.volume(k) > 0)) continue;
                sum += prices.volume(k);
                known++;
            }
            usual[i] = known < 15 ? 0 : sum / known;
        }
        return usual;
    }
}
