package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.PastCases;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What came of patterns, indicator signals, strategies and pullbacks in the past: measured on the
 * daily prices the application has collected, always compared with what the other shares did over
 * the same days without the signal. It describes the past and promises nothing.
 *
 * <p>Found through {@code ResearchServices.find(Evidence.class)}. All answers but {@link #past} come from
 * memory and return at once, so they may be asked on the UI thread; an empty answer means that nothing
 * is measured yet. {@link EvidenceIds} builds the ids, {@link EvidenceText} the words:
 *
 * <pre>{@code
 * evidence.closest(EvidenceIds.pattern("hammer"), evidence.situation(isin))
 *         .map(EvidenceText::brief)   // "Nach 10 Tagen in 54 % höher (sonst 52 %), 214 Fälle"
 * }</pre>
 *
 * <p>Not to be confused with {@code application.insight.Evidence}, the raw data an analysis reads.
 */
public interface Evidence {
    /** Everything that is measured, in display order. */
    List<EvidenceSubject> subjects();

    default Optional<EvidenceSubject> subject(String id) {
        return subjects().stream().filter(subject -> subject.id().equals(id)).findFirst();
    }

    /** The track record in exactly this situation; empty when it was not measured. */
    Optional<EvidenceReport> report(String subjectId, Situation situation);

    /**
     * The track record in this situation or, when it has too few cases, in the next wider one that
     * has enough. The report says which situation it is about. When even the widest has too few, it
     * is returned nevertheless, so that the number of cases can be shown.
     */
    default Optional<EvidenceReport> closest(String subjectId, Situation situation) {
        Optional<EvidenceReport> last = Optional.empty();
        for (Situation step : situation.widening()) {
            Optional<EvidenceReport> report = report(subjectId, step);
            if (report.isEmpty()) continue;
            if (report.get().headline().enough()) return report;
            last = report;
        }
        return last;
    }

    /** What the share was in at its newest measured close; {@link Situation#ANY} for a share that is not measured. */
    Situation situation(String isin);

    /**
     * How a market was doing at its newest measured close; for all markets together what they have in common.
     * {@link Situation.Phase#ANY} where that is not known or the markets differ.
     */
    default Situation.Phase phase(Situation.Market market) {
        return Situation.Phase.ANY;
    }

    /** The signals the share gave within its newest trading days, newest first. */
    List<SignalDay> signals(String isin, int tradingDays);

    /** The signals all measured shares of a market gave within the newest trading days, newest first. */
    List<SignalDay> signals(Situation.Market market, int tradingDays);

    /**
     * Which shares show a signal at the moment: by the id of the signal those that are in this situation now and gave it
     * within the newest trading days of the market. Every share stands there once, with the newest day it gave the signal;
     * the newest come first.
     */
    default Map<String, List<SignalDay>> showing(Situation situation, int tradingDays) {
        Map<String, Boolean> fitting = new HashMap<>();
        Map<String, List<SignalDay>> found = new HashMap<>();
        Set<List<String>> seen = new HashSet<>();
        for (SignalDay signal : signals(situation.market(), tradingDays)) {
            if (!fitting.computeIfAbsent(signal.isin(), isin -> situation.covers(situation(isin)))) continue;
            if (seen.add(List.of(signal.subject(), signal.isin()))) found.computeIfAbsent(signal.subject(), none -> new ArrayList<>()).add(signal);
        }
        return found;
    }

    /** The same for one signal. */
    default List<SignalDay> showing(String subjectId, Situation situation, int tradingDays) {
        return showing(situation, tradingDays).getOrDefault(subjectId, List.of());
    }

    /**
     * What became of a signal case by case, for a purchase at the next open. Reads what is stored: some milliseconds for one
     * share, up to three seconds for the first question about all of them. So not on the UI thread.
     *
     * @param situation where and when the signals were given; of one share its market does not matter
     * @param isin      one share: every case, those that still run among them. Blank for all shares: only the newest ones that
     *                  have lasted long enough
     * @param days      trading days a share would have been held
     * @return none for a share that is not measured, and as long as the measurement does not follow the rules in force
     */
    default PastCases past(String subjectId, Situation situation, String isin, int days) {
        return PastCases.none(days);
    }

    EvidenceStatus status();

    /** Whether the answers rest on the rules in force; false from a change of the rules until everything is measured anew. */
    default boolean current() {
        return true;
    }

    /** Stops the measurement where it is, until {@link #resume} or the next start of the application. What is measured can still be read. */
    default void pause() {
    }

    /** Goes on after {@link #pause}, or tries again after a failure. */
    default void resume() {
    }

    /** Told after new results or a new state; on any thread. */
    Subscription observe(Runnable changed);

    /** Nothing measured: the stand-in where the service is missing. */
    static Evidence none() {
        return new Evidence() {
            @Override public List<EvidenceSubject> subjects() {
                return List.of();
            }

            @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
                return Optional.empty();
            }

            @Override public Situation situation(String isin) {
                return Situation.ANY;
            }

            @Override public List<SignalDay> signals(String isin, int tradingDays) {
                return List.of();
            }

            @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
                return List.of();
            }

            @Override public EvidenceStatus status() {
                return EvidenceStatus.NOTHING;
            }

            @Override public Subscription observe(Runnable changed) {
                return () -> { };
            }
        };
    }
}
