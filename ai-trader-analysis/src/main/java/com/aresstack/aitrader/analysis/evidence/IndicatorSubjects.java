package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.sound.IndicatorSignal;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The moments at which the indicators of the chart say something. Which moment that is comes from
 * {@link IndicatorSignal}, the same rule that lets an indicator sound in the chart, stepped through
 * the history day by day; the parameters are those the chart starts with.
 */
final class IndicatorSubjects implements SignalSource {
    /**
     * @param id    part of the subject's id
     * @param other a second average the first one has to cross; null for the indicator's own moment
     * @param up    what it says when the value goes up through its line, with the usual reading
     */
    private record Moment(String id, IndicatorSpec spec, IndicatorSpec other, String up, Expectation upReading, String down,
                          Expectation downReading) {
    }

    private static final Expectation HIGHER = Expectation.HIGHER;
    private static final Expectation LOWER = Expectation.LOWER;

    private static final List<Moment> MOMENTS = List.of(
            priceCross("sma-20", average(IndicatorType.SMA, 20), "den 20-Tage-Durchschnitt"),
            priceCross("sma-50", average(IndicatorType.SMA, 50), "den 50-Tage-Durchschnitt"),
            priceCross("sma-200", average(IndicatorType.SMA, 200), "den 200-Tage-Durchschnitt"),
            priceCross("ema-20", average(IndicatorType.EMA, 20), "den exponentiellen 20-Tage-Durchschnitt"),
            priceCross("wma-14", average(IndicatorType.WMA, 14), "den gewichteten 14-Tage-Durchschnitt"),
            new Moment("sma-50-200", average(IndicatorType.SMA, 50), average(IndicatorType.SMA, 200),
                    "Goldenes Kreuz: 50-Tage-Durchschnitt steigt über den 200-Tage-Durchschnitt", HIGHER,
                    "Todeskreuz: 50-Tage-Durchschnitt fällt unter den 200-Tage-Durchschnitt", LOWER),
            tooFar("bollinger", IndicatorType.BOLLINGER, "Kurs steigt über das obere Bollinger-Band", "Kurs fällt unter das untere Bollinger-Band"),
            tooFar("envelopes", IndicatorType.ENVELOPES, "Kurs steigt über die obere Hüllkurve", "Kurs fällt unter die untere Hüllkurve"),
            tooFar("rsi", IndicatorType.RSI, "RSI steigt über 70 (überkauft)", "RSI fällt unter 30 (überverkauft)"),
            tooFar("stochastic-fast", IndicatorType.STOCHASTIC_FAST, "Schnelle Stochastik steigt über 80 (überkauft)",
                    "Schnelle Stochastik fällt unter 20 (überverkauft)"),
            tooFar("stochastic-slow", IndicatorType.STOCHASTIC_SLOW, "Langsame Stochastik steigt über 80 (überkauft)",
                    "Langsame Stochastik fällt unter 20 (überverkauft)"),
            tooFar("cci", IndicatorType.CCI, "CCI steigt über 100 (überkauft)", "CCI fällt unter -100 (überverkauft)"),
            tooFar("williams-r", IndicatorType.WILLIAMS_R, "Williams %R steigt über -20 (überkauft)", "Williams %R fällt unter -80 (überverkauft)"),
            follows("macd", IndicatorType.MACD, "MACD steigt über seine Signallinie", "MACD fällt unter seine Signallinie"),
            follows("momentum", IndicatorType.MOMENTUM, "Momentum steigt über null", "Momentum fällt unter null"),
            follows("roc", IndicatorType.ROC, "Änderungsrate steigt über null", "Änderungsrate fällt unter null"));

    private final IndicatorEngine engine;

    IndicatorSubjects(IndicatorEngine engine) {
        this.engine = engine;
    }

    private static IndicatorSpec average(IndicatorType type, int period) {
        return new IndicatorSpec(type, Map.of("period", (double) period));
    }

    private static Moment priceCross(String id, IndicatorSpec spec, String line) {
        return new Moment(id, spec, null, "Kurs steigt über " + line, HIGHER, "Kurs fällt unter " + line, LOWER);
    }

    /** Leaving a band or a level upwards is read as "went too far", so a turn is expected. */
    private static Moment tooFar(String id, IndicatorType type, String up, String down) {
        return new Moment(id, IndicatorSpec.of(type), null, up, LOWER, down, HIGHER);
    }

    private static Moment follows(String id, IndicatorType type, String up, String down) {
        return new Moment(id, IndicatorSpec.of(type), null, up, HIGHER, down, LOWER);
    }

    /** The indicator a signal comes from. */
    static Optional<IndicatorType> type(String signal) {
        return MOMENTS.stream().filter(moment -> signal.equals(EvidenceIds.indicator(moment.id(), true)) || signal.equals(EvidenceIds.indicator(moment.id(), false)))
                .map(moment -> moment.spec().type()).findFirst();
    }

    @Override public List<EvidenceSubject> subjects() {
        List<EvidenceSubject> subjects = new ArrayList<>();
        for (Moment moment : MOMENTS) {
            String rule = "Gezählt wird der Tag, an dem es nach dem Tagesschluss zum ersten Mal zutrifft.";
            subjects.add(new EvidenceSubject(EvidenceIds.indicator(moment.id(), true), EvidenceFamily.INDICATOR, moment.up(), moment.upReading(), rule));
            subjects.add(new EvidenceSubject(EvidenceIds.indicator(moment.id(), false), EvidenceFamily.INDICATOR, moment.down(), moment.downReading(), rule));
        }
        return subjects;
    }

    @Override public void find(PriceHistory prices, Sink sink) {
        List<Candle> candles = prices.candles();
        if (candles.isEmpty()) return;
        for (Moment moment : MOMENTS) find(moment, candles, sink);
    }

    private void find(Moment moment, List<Candle> candles, Sink sink) {
        IndicatorResult result = engine.compute(moment.spec(), candles);
        IndicatorResult other = moment.other() == null ? null : engine.compute(moment.other(), candles);
        int first = Math.max(result.warmUp(), other == null ? 0 : other.warmUp());
        String up = EvidenceIds.indicator(moment.id(), true);
        String down = EvidenceIds.indicator(moment.id(), false);
        IndicatorSignal signal = new IndicatorSignal();
        for (int i = first; i < candles.size(); i++) {
            Optional<IndicatorSignal.Direction> direction = signal.next(result, candles.subList(0, i + 1), other);
            if (direction.isPresent()) sink.at(direction.get() == IndicatorSignal.Direction.UP ? up : down, i);
        }
    }

    /** One signal alone, in candles of any length; the sink also hears of its opposite. */
    void find(String subject, List<Candle> candles, Sink sink) {
        if (!candles.isEmpty()) moment(subject).ifPresent(moment -> find(moment, candles, sink));
    }

    /** So many candles the indicator has to have before its first value; zero for a signal that is not one of these. */
    static int warmUp(String subject) {
        return moment(subject).map(moment -> Math.max(moment.spec().warmUp(), moment.other() == null ? 0 : moment.other().warmUp())).orElse(0);
    }

    private static Optional<Moment> moment(String subject) {
        return MOMENTS.stream().filter(one -> subject.equals(EvidenceIds.indicator(one.id(), true)) || subject.equals(EvidenceIds.indicator(one.id(), false))).findFirst();
    }
}
