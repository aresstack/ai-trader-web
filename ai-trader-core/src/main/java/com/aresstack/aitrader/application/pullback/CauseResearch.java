package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.CauseFinding;

import java.time.Instant;
import java.util.List;

/**
 * What the search for the reason of one fall has brought in, before anything is weighed. The weighing is
 * done anew whenever prices change, so what is kept are the reports, not the conclusion.
 *
 * @param silent   sources that could not be asked, each with the reason
 * @param written  half a sentence of a language model about one of the reports; empty without one
 * @param about    id of the report it speaks of; empty without one
 * @param thorough whether every source was asked, also the scarce ones
 */
public record CauseResearch(List<CauseCandidate> candidates, List<String> silent, String written, String about, boolean thorough, Instant at) {
    /** Reports kept per fall; more than one can read, and enough for every kind of reason. */
    public static final int MOST = 60;

    public CauseResearch {
        candidates = candidates == null ? List.of() : List.copyOf(candidates.size() > MOST ? candidates.subList(0, MOST) : candidates);
        silent = silent == null ? List.of() : List.copyOf(silent);
        written = written == null ? "" : written.strip();
        about = about == null ? "" : about;
    }

    /** The finding with the sentence of the model put in front again, as long as its report still counts. */
    public CauseFinding write(CauseFinding finding) {
        return written.isEmpty() ? finding : CausePrompt.write(finding, about, written);
    }

    public CauseResearch with(String sentence, String report) {
        return new CauseResearch(candidates, silent, sentence, report, thorough, at);
    }
}
