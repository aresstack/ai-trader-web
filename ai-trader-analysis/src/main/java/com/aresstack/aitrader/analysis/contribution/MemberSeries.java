package com.aresstack.aitrader.analysis.contribution;

import java.time.Instant;
import java.util.Objects;

/**
 * Closing prices of one index member, aligned to the columns of the index.
 *
 * @param id        identity of the member, e.g. its ISIN
 * @param group     sector or industry, empty when unknown
 * @param closes    one close per index column; {@code NaN} where no price was traded or delivered
 * @param validFrom the member belongs to the index from this instant on; null for "as far back as known"
 * @param validTo   the member left the index at this instant; null while it is a member
 * @param source    where the prices come from, for the reader
 */
public record MemberSeries(String id, String name, String group, double[] closes, Instant validFrom, Instant validTo,
                           String source) {
    public MemberSeries {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(closes, "closes");
        name = name == null || name.isBlank() ? id : name;
        group = group == null ? "" : group;
        source = source == null ? "" : source;
    }

    public MemberSeries(String id, String name, double[] closes) {
        this(id, name, "", closes, null, null, "");
    }

    boolean memberAt(Instant time) {
        return (validFrom == null || !time.isBefore(validFrom)) && (validTo == null || time.isBefore(validTo));
    }
}
