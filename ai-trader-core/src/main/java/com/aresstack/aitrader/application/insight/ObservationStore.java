package com.aresstack.aitrader.application.insight;

import com.aresstack.aitrader.domain.insight.DataSource;
import com.aresstack.aitrader.domain.insight.Observation;

import java.time.Instant;
import java.util.List;

/**
 * The lasting data stock analyses read from, so a value is fetched once and not anew for every question. A value
 * that a source later corrects is kept next to the corrected one; reading returns the latest import per moment.
 */
public interface ObservationStore {
    /** Enters a source in the catalogue or updates its description. */
    void register(DataSource source);

    /**
     * Stores the values. A value that is already there unchanged is skipped; a changed one is added as a revision.
     *
     * @return how many were written
     */
    int record(List<Observation> observations);

    /** The values of one subject and metric in the period, oldest first, the latest revision of each moment. */
    List<Observation> read(String subject, String metric, Instant from, Instant to);

    /** The catalogue with how much the store holds of each source. */
    List<DataSource> sources();
}
