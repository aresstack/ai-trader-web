package com.aresstack.aitrader.application.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One finished measurement.
 *
 * @param rules      fingerprint of the rules that found the signals; other rules need a new measurement
 * @param securities shares it covers
 * @param newestDay  newest trading day among them
 * @param phases     how each market was doing on its newest day; a market whose history is too short is missing
 */
public record EvidenceResults(String rules, Instant measuredAt, int securities, LocalDate newestDay,
                              Map<Situation.Market, Situation.Phase> phases, List<EvidenceReport> reports) {
    public EvidenceResults {
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(measuredAt, "measuredAt");
        Objects.requireNonNull(newestDay, "newestDay");
        phases = Map.copyOf(phases);
        reports = List.copyOf(reports);
    }
}
