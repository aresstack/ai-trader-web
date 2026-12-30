package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternTolerance;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Every pattern of the catalogue as something that can be measured. A candlestick pattern is one
 * signal. A chart formation is up to three: when its shape is recognised, when a close beyond its
 * trigger line confirms it, and when a close beyond the opposite level shows that it did not hold.
 *
 * <p>A formation that can break either way has no direction while it is open. Its later direction
 * is known only with the break, so nothing recorded at the recognition may use it.
 */
public final class PatternSubjects implements SignalSource {
    private static final Set<PatternKind> EVERY = EnumSet.allOf(PatternKind.class);

    private final PatternRegistry registry = PatternRegistry.standard();
    private final PatternSettings settings;

    /** @param settings the tolerances the patterns are recognised with */
    PatternSubjects(PatternSettings settings) {
        this.settings = settings;
    }

    /** The measured signal a match stands for as it is now: recognised, confirmed or failed. */
    public static String of(PatternMatch match) {
        PatternKind kind = match.kind();
        if (kind.category() == PatternCategory.CANDLE) return EvidenceIds.pattern(kind.id());
        if (directedFromStart(kind)) return EvidenceIds.pattern(kind.id(), match.direction() == PatternDirection.BULLISH);
        return switch (match.status()) {
            case CONFIRMED -> breakout(match);
            case FAILED -> EvidenceIds.failure(kind.id());
            case FORMING, EXPIRED -> EvidenceIds.pattern(kind.id());
        };
    }

    /** These occur in both directions and show theirs as soon as they are recognised. */
    static boolean directedFromStart(PatternKind kind) {
        return kind == PatternKind.AUTO_TREND || kind == PatternKind.ELLIOTT_WAVE;
    }

    private static boolean breaksEitherWay(PatternKind kind) {
        return kind.category() == PatternCategory.CHART && kind.direction() == PatternDirection.NEUTRAL && !directedFromStart(kind);
    }

    private static String breakout(PatternMatch match) {
        return breakout(match.kind(), match.direction() == PatternDirection.BULLISH);
    }

    private static String breakout(PatternKind kind, boolean upwards) {
        return breaksEitherWay(kind) ? EvidenceIds.breakout(kind.id(), upwards) : EvidenceIds.breakout(kind.id());
    }

    /**
     * The measured signal at which one acts on a pattern: a candlestick pattern when it is complete, a formation when it is
     * left on a side.
     *
     * @param upwards for shapes that occur in both directions: the one after which rising prices are expected
     */
    public static String acting(PatternKind kind, boolean upwards) {
        return switch (kind.category()) {
            case CANDLE -> EvidenceIds.pattern(kind.id());
            case CHART, TREND -> kind == PatternKind.AUTO_TREND ? EvidenceIds.pattern(kind.id(), upwards)
                    // Five waves in one direction are counted before a countermove is expected.
                    : kind == PatternKind.ELLIOTT_WAVE ? EvidenceIds.pattern(kind.id(), !upwards) : breakout(kind, upwards);
        };
    }

    @Override public List<EvidenceSubject> subjects() {
        List<EvidenceSubject> subjects = new ArrayList<>();
        for (PatternKind kind : PatternKind.values()) {
            Expectation expectation = expectation(kind.direction());
            if (kind.category() == PatternCategory.CANDLE) {
                subjects.add(new EvidenceSubject(EvidenceIds.pattern(kind.id()), EvidenceFamily.CANDLE_PATTERN, kind.label(), expectation,
                        "Das Kerzenmuster „" + kind.label() + "“ ist mit dem Tagesschluss vollständig."));
            } else if (kind == PatternKind.AUTO_TREND) {
                subjects.add(chart(EvidenceIds.pattern(kind.id(), true), "Aufwärtstrend erkannt", Expectation.HIGHER,
                        "Höhere Hochs und höhere Tiefs sind mit dem Tagesschluss bestätigt."));
                subjects.add(chart(EvidenceIds.pattern(kind.id(), false), "Abwärtstrend erkannt", Expectation.LOWER,
                        "Tiefere Hochs und tiefere Tiefs sind mit dem Tagesschluss bestätigt."));
            } else if (kind == PatternKind.ELLIOTT_WAVE) {
                subjects.add(chart(EvidenceIds.pattern(kind.id(), true), "Elliott-Welle aufwärts vollendet", Expectation.LOWER,
                        "Fünf Wellen aufwärts sind gezählt, danach wird eine Gegenbewegung erwartet."));
                subjects.add(chart(EvidenceIds.pattern(kind.id(), false), "Elliott-Welle abwärts vollendet", Expectation.HIGHER,
                        "Fünf Wellen abwärts sind gezählt, danach wird eine Gegenbewegung erwartet."));
            } else {
                subjects.add(chart(EvidenceIds.pattern(kind.id()), kind.label() + " erkannt", expectation,
                        "Die Form „" + kind.label() + "“ ist erkennbar, die Auslöselinie ist noch nicht gebrochen."));
                if (breaksEitherWay(kind)) {
                    subjects.add(chart(EvidenceIds.breakout(kind.id(), true), kind.label() + ", Ausbruch nach oben", Expectation.HIGHER,
                            "Ein Tagesschluss liegt über der oberen Begrenzung."));
                    subjects.add(chart(EvidenceIds.breakout(kind.id(), false), kind.label() + ", Ausbruch nach unten", Expectation.LOWER,
                            "Ein Tagesschluss liegt unter der unteren Begrenzung."));
                } else {
                    subjects.add(chart(EvidenceIds.breakout(kind.id()), kind.label() + " bestätigt", expectation,
                            "Ein Tagesschluss jenseits der Auslöselinie bestätigt die Form."));
                    subjects.add(chart(EvidenceIds.failure(kind.id()), kind.label() + " gescheitert", opposite(expectation),
                            "Ein Tagesschluss jenseits der Gegenseite zeigt, dass die Form nicht gehalten hat."));
                }
            }
        }
        return subjects;
    }

    private static EvidenceSubject chart(String id, String label, Expectation expectation, String rule) {
        return new EvidenceSubject(id, EvidenceFamily.CHART_PATTERN, label, expectation, rule);
    }

    private static Expectation expectation(PatternDirection direction) {
        return switch (direction) {
            case BULLISH -> Expectation.HIGHER;
            case BEARISH -> Expectation.LOWER;
            case NEUTRAL -> Expectation.OPEN;
        };
    }

    private static Expectation opposite(Expectation expectation) {
        return switch (expectation) {
            case HIGHER -> Expectation.LOWER;
            case LOWER -> Expectation.HIGHER;
            case OPEN -> Expectation.OPEN;
        };
    }

    @Override public String choices() {
        StringBuilder values = new StringBuilder();
        for (PatternTolerance tolerance : PatternTolerance.values()) {
            values.append(tolerance.id()).append('=').append(settings.value(tolerance)).append(' ');
        }
        return values.toString();
    }

    @Override public void find(PriceHistory prices, Sink sink) {
        // Always the whole catalogue, as the chart does it: some shapes step back for others.
        PatternSeries series = PatternSeries.of(prices.opens(), prices.highs(), prices.lows(), prices.closes());
        for (PatternMatch match : registry.detect(series, EVERY, settings)) {
            PatternKind kind = match.kind();
            if (kind.category() == PatternCategory.CANDLE) {
                sink.at(EvidenceIds.pattern(kind.id()), match.knownIndex());
            } else if (directedFromStart(kind)) {
                sink.at(EvidenceIds.pattern(kind.id(), match.direction() == PatternDirection.BULLISH), match.knownIndex());
            } else {
                sink.at(EvidenceIds.pattern(kind.id()), match.knownIndex());
                if (match.status() == PatternMatch.Status.CONFIRMED) sink.at(breakout(match), match.resolvedIndex());
                if (match.status() == PatternMatch.Status.FAILED) sink.at(EvidenceIds.failure(kind.id()), match.resolvedIndex());
            }
        }
    }
}
