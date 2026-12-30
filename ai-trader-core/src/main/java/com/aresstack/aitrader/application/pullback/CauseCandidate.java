package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseKind;
import com.aresstack.aitrader.domain.pullback.CauseReport;

import java.util.Objects;

/**
 * Something that was reported about a company and may be the reason of its fall.
 *
 * @param kind     what it is, where the source says so itself; null when only the headline tells
 * @param sentence what happened in half a sentence, in German; empty when only the headline says it
 */
public record CauseCandidate(CauseReport report, CauseKind kind, String sentence) {
    public CauseCandidate {
        Objects.requireNonNull(report, "report");
        sentence = sentence == null ? "" : sentence.strip();
    }

    public static CauseCandidate headline(CauseReport report) {
        return new CauseCandidate(report, null, "");
    }
}
