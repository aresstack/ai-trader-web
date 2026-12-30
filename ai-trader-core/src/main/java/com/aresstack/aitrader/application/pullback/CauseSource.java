package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackStock;

import java.time.Instant;
import java.util.List;

/**
 * Where reports about a company come from: the event calendar, news sources, mandatory
 * announcements, insider reports. Blocking; asked on worker threads.
 */
public interface CauseSource {
    /** What it costs to ask. */
    enum Effort {
        /** Already in memory. */
        NONE,
        /** A request without a tight limit; asked for the first rows of a list. */
        REQUEST,
        /** A small daily allowance or a slow source; asked only for the stock the user looks at. */
        SCARCE
    }

    /**
     * @param silent why the source had no answer, with its name, e.g. "Finnhub: kein Schlüssel hinterlegt"; empty when it answered
     */
    record Answer(List<CauseCandidate> candidates, List<String> silent) {
        public Answer {
            candidates = candidates == null ? List.of() : List.copyOf(candidates);
            silent = silent == null ? List.of() : List.copyOf(silent);
        }

        public static Answer of(List<CauseCandidate> candidates) {
            return new Answer(candidates, List.of());
        }

        public static Answer silent(String reason) {
            return new Answer(List.of(), List.of(reason));
        }
    }

    String name();

    Effort effort();

    /** Everything it has about the company in this time. */
    Answer reports(PullbackStock stock, Instant from, Instant until);
}
