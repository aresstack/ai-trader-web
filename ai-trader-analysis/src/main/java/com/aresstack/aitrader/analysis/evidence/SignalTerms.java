package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;

import java.util.Map;
import java.util.Optional;

/**
 * The word under which a glossary explains what a signal is about: the pattern behind it, the indicator, the strategy or the
 * kind of fall. All signals of one formation lead to the same word.
 */
public final class SignalTerms {
    private static final String PULLBACK = "Rücksetzer", UPWARDS = "Aufwärtstrend", DOWNWARDS = "Abwärtstrend";
    /** Moves of the price and strategies that go by another word than their own name. */
    private static final Map<String, String> WORDS = Map.ofEntries(
            Map.entry(EvidenceIds.pullback("gap-down-5"), "Kurslücke"),
            Map.entry(EvidenceIds.pullback("day-loss-8"), "Fallendes Messer"),
            Map.entry(EvidenceIds.pullback("week-loss-10"), "Fallendes Messer"),
            Map.entry(EvidenceIds.pullback("sell-off"), "Ausverkauf"),
            Map.entry(EvidenceIds.pullback("first-recovery"), "Boden"),
            Map.entry(EvidenceIds.pullback("year-low"), "Jahrestief"),
            Map.entry(EvidenceIds.indicator("year-extreme", true), "Jahreshoch"),
            Map.entry(EvidenceIds.indicator("volume-peak", true), "Relatives Volumen"),
            Map.entry(EvidenceIds.indicator("volume-peak", false), "Relatives Volumen"),
            Map.entry(EvidenceIds.pattern("auto-trend", true), UPWARDS),
            Map.entry(EvidenceIds.pattern("auto-trend", false), DOWNWARDS),
            Map.entry(EvidenceIds.strategyBuy("k24-candle-patterns"), "Kerzenmuster"),
            Map.entry(EvidenceIds.strategySell("k24-candle-patterns"), "Kerzenmuster"),
            Map.entry(EvidenceIds.strategyBuy("k25-chart-patterns"), "Chartmuster"),
            Map.entry(EvidenceIds.strategySell("k25-chart-patterns"), "Chartmuster"));

    private SignalTerms() {
    }

    public static String of(EvidenceSubject signal) {
        String word = WORDS.get(signal.id());
        if (word != null) return word;
        for (TrendHorizon horizon : TrendHorizon.values()) {
            if (signal.id().equals(TrendSubjects.of(horizon, true))) return UPWARDS;
            if (signal.id().equals(TrendSubjects.of(horizon, false))) return DOWNWARDS;
        }
        // "Goldenes Kreuz: 50-Tage-Durchschnitt steigt über …" carries its own word.
        int colon = signal.label().indexOf(':');
        if (colon > 0) return signal.label().substring(0, colon);
        return switch (signal.family()) {
            case CANDLE_PATTERN, CHART_PATTERN -> pattern(signal.id()).map(PatternKind::label).orElse(signal.label());
            case INDICATOR -> IndicatorSubjects.type(signal.id()).map(IndicatorType::label).orElse(signal.label());
            case STRATEGY -> signal.label();
            case PULLBACK -> PULLBACK;
        };
    }

    private static Optional<PatternKind> pattern(String signal) {
        for (PatternKind kind : PatternKind.values()) {
            String id = EvidenceIds.pattern(kind.id());
            if (signal.equals(id) || signal.startsWith(id + "/")) return Optional.of(kind);
        }
        return Optional.empty();
    }
}
