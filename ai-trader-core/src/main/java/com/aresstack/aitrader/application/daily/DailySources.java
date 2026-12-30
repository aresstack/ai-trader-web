package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.domain.briefing.daily.DailyKind;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.function.Consumer;

/** Reads everything a report is made of from what the program already has. */
public interface DailySources {
    /**
     * Blocks until all of it has been read or given up; a source that fails leaves a gap with its reason.
     *
     * @param progress told in a few words what is being read, e.g. "Meldungen"
     */
    DailyInputs read(DailyKind kind, Instant now, Consumer<String> progress);

    /** Names of companies and indexes the program knows, so that one no statement names is noticed in a report. */
    default Collection<String> knownNames() {
        return List.of();
    }
}
