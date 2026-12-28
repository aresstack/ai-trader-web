package com.aresstack.aitrader.domain.insight;

import java.time.Instant;

/**
 * One entry of the data source catalogue, with what the store holds of it.
 *
 * @param id           stable id, e.g. {@code broker-daily}
 * @param label        what the user reads
 * @param content      what kind of data it delivers
 * @param terms        under which conditions it may be read and stored
 * @param observations how many values the store holds of it
 * @param lastImport   when the store last received a value of it; null when never
 */
public record DataSource(String id, String label, String content, String terms, long observations, Instant lastImport) {
    public DataSource {
        label = label == null || label.isBlank() ? id : label;
        content = content == null ? "" : content;
        terms = terms == null ? "" : terms;
    }

    public DataSource(String id, String label, String content, String terms) {
        this(id, label, content, terms, 0, null);
    }
}
