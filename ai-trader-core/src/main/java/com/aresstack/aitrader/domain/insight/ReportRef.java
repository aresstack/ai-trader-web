package com.aresstack.aitrader.domain.insight;

import java.util.Objects;

/** One stored version of a report. */
public record ReportRef(String reportId, int version) {
    public ReportRef {
        Objects.requireNonNull(reportId, "reportId");
        if (version < 1) throw new IllegalArgumentException("Berichtsversionen beginnen bei 1.");
    }

    @Override public String toString() {
        return reportId + " v" + version;
    }
}
