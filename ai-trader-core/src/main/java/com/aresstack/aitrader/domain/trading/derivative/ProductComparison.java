package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Finding;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Candidates of one search measured against one profile. "No match" is a valid outcome. Among
 * candidates that reach the target similarly, the one with the smaller worst-scenario loss is
 * preferred; a few historical cases never make a general verdict on a product kind.
 *
 * @param frozenAt  moment the candidate list was frozen
 * @param preferred the preferred candidate; empty when none qualifies
 */
public record ProductComparison(ValuationProfile profile, MarketInputs inputs, Instant frozenAt,
                                List<ProductAssessment> assessments, Optional<ProductAssessment> preferred,
                                List<Finding> findings, String modelVersion) {
    public ProductComparison {
        assessments = assessments == null ? List.of() : List.copyOf(assessments);
        preferred = preferred == null ? Optional.empty() : preferred;
        findings = findings == null ? List.of() : List.copyOf(findings);
        modelVersion = modelVersion == null ? "" : modelVersion;
    }

    public List<ProductAssessment> inBucket(int bucket) {
        return assessments.stream().filter(assessment -> assessment.maturityBucket() == bucket).toList();
    }
}
