package com.aresstack.aitrader.domain.evidence;

import java.util.Objects;

/**
 * One signal whose track record is measured.
 *
 * @param id          stable key, see {@code EvidenceIds}; never shown
 * @param label       name shown to the user, e.g. "Doppelboden, Ausbruch"
 * @param expectation the usual reading of the signal
 * @param rule        one sentence that says when the signal counts as given
 */
public record EvidenceSubject(String id, EvidenceFamily family, String label, Expectation expectation, String rule) {
    public EvidenceSubject {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(family, "family");
        Objects.requireNonNull(expectation, "expectation");
        label = label == null || label.isBlank() ? id : label.strip();
        rule = rule == null ? "" : rule.strip();
    }
}
