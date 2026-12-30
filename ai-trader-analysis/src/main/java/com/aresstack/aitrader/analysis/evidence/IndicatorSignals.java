package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;

import java.util.ArrayList;
import java.util.List;

/**
 * The measured signals of the indicators, for whoever waits for one of them, also in other candles than those of a
 * day. What counts as a signal is decided in one place, so what goes off is what was measured.
 */
public final class IndicatorSignals {
    private static final IndicatorSubjects SUBJECTS = new IndicatorSubjects(new Ta4jIndicatorEngine());

    private IndicatorSignals() {
    }

    /** All of them with their names and their usual reading. */
    public static List<EvidenceSubject> all() {
        return SUBJECTS.subjects();
    }

    /** So many candles there have to be before the signal can show for the first time. */
    public static int warmUp(String subject) {
        return IndicatorSubjects.warmUp(subject);
    }

    /** The places in the list at whose close the signal was given, oldest first. */
    public static List<Integer> given(String subject, List<Candle> candles) {
        List<Integer> places = new ArrayList<>();
        SUBJECTS.find(subject, candles, (id, index) -> {
            if (id.equals(subject)) places.add(index);
        });
        return places;
    }
}
