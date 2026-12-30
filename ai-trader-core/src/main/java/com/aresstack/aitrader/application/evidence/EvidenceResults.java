package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceReport;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * One finished measurement.
 *
 * @param rules      fingerprint of the rules that found the signals; other rules need a new measurement
 * @param securities shares it covers
 * @param newestDay  newest trading day among them
 */
public record EvidenceResults(String rules, Instant measuredAt, int securities, LocalDate newestDay, List<EvidenceReport> reports) {
    public EvidenceResults {
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(measuredAt, "measuredAt");
        Objects.requireNonNull(newestDay, "newestDay");
        reports = List.copyOf(reports);
    }
}
