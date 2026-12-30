package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackMark;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * What outlives a restart: the falls the user marked, and the reports that were found about falls. They
 * are worth keeping because a news source forgets a headline sooner than a price recovers.
 */
public interface PullbackStore {
    List<PullbackMark> marks();

    void saveMarks(List<PullbackMark> marks);

    /** What was found out earlier about the fall of this stock on this day. */
    Optional<CauseResearch> research(String isin, LocalDate fallDay);

    void saveResearch(String isin, LocalDate fallDay, CauseResearch research);

    static PullbackStore inMemory() {
        return new PullbackStore() {
            private List<PullbackMark> marks = List.of();
            private final Map<String, CauseResearch> known = new HashMap<>();

            @Override public synchronized List<PullbackMark> marks() {
                return marks;
            }

            @Override public synchronized void saveMarks(List<PullbackMark> changed) {
                marks = List.copyOf(changed);
            }

            @Override public synchronized Optional<CauseResearch> research(String isin, LocalDate fallDay) {
                return Optional.ofNullable(known.get(isin + "/" + fallDay));
            }

            @Override public synchronized void saveResearch(String isin, LocalDate fallDay, CauseResearch research) {
                known.put(isin + "/" + fallDay, research);
            }
        };
    }
}
