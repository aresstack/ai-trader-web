package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.domain.world.CaseReport;

import java.util.List;

/**
 * Keeps the reports of the running events, because the news sources forget them after a few weeks and an event such
 * as a trade dispute lasts for months.
 */
public interface CaseArchive {
    /** What was kept, in any order; empty when there is nothing or it cannot be read. */
    List<CaseReport> load();

    /** Replaces what was kept. */
    void save(List<CaseReport> reports);

    /** Keeps nothing: for tests and for a program run without its folder. */
    static CaseArchive none() {
        return new CaseArchive() {
            @Override
            public List<CaseReport> load() {
                return List.of();
            }

            @Override
            public void save(List<CaseReport> reports) {
            }
        };
    }
}
