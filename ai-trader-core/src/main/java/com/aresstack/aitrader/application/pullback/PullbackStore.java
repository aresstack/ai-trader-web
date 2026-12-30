package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseFinding;
import com.aresstack.aitrader.domain.pullback.PullbackMark;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What outlives a restart: the falls the user marked, and the reasons that were found. A reason is
 * worth keeping because a news source forgets a headline sooner than a price recovers.
 */
public interface PullbackStore {
    List<PullbackMark> marks();

    void saveMarks(List<PullbackMark> marks);

    /** The reason found earlier for the fall of this stock on this day. */
    Optional<CauseFinding> finding(String isin, LocalDate fallDay);

    void saveFinding(String isin, LocalDate fallDay, CauseFinding finding);

    static PullbackStore inMemory() {
        return new PullbackStore() {
            private List<PullbackMark> marks = List.of();
            private final Map<String, CauseFinding> findings = new HashMap<>();

            @Override public synchronized List<PullbackMark> marks() {
                return marks;
            }

            @Override public synchronized void saveMarks(List<PullbackMark> changed) {
                marks = List.copyOf(changed);
            }

            @Override public synchronized Optional<CauseFinding> finding(String isin, LocalDate fallDay) {
                return Optional.ofNullable(findings.get(isin + "/" + fallDay));
            }

            @Override public synchronized void saveFinding(String isin, LocalDate fallDay, CauseFinding finding) {
                findings.put(isin + "/" + fallDay, finding);
            }
        };
    }
}
