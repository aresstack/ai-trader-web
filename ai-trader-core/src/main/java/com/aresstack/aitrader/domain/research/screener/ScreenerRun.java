package com.aresstack.aitrader.domain.research.screener;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One complete, accepted run of a profile: the hits and their rank at that time. A run is never
 * changed afterwards; later quotes do not alter which instruments were hits.
 *
 * @param filters     the filters the run was made with, so a later profile change stays visible
 * @param retrievedAt when the table was taken over
 */
public record ScreenerRun(String profileId, List<String> filters, List<String> columns, List<ScreenerRow> rows,
                          Integer reportedTotal, ScreenerTable.Access mode, Instant retrievedAt, String dataAsOf,
                          List<String> notes) {
    public ScreenerRun {
        Objects.requireNonNull(profileId, "profileId");
        Objects.requireNonNull(retrievedAt, "retrievedAt");
        filters = filters == null ? List.of() : List.copyOf(filters);
        columns = columns == null ? List.of() : List.copyOf(columns);
        rows = rows == null ? List.of() : List.copyOf(rows);
        mode = mode == null ? ScreenerTable.Access.MANUAL : mode;
        dataAsOf = dataAsOf == null ? "" : dataAsOf;
        notes = notes == null ? List.of() : List.copyOf(notes);
    }
}
