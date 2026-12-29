package com.aresstack.aitrader.application.context;

import java.util.List;

/**
 * What a provider knows about one company beyond news: e.g. how its results compared with the estimates, what
 * analysts recommend, when it reports next. Every part stands on its own, because providers release parts
 * differently per plan: a part the provider withholds is reported as missing and costs none of the others.
 */
public interface CompanyFactsPort {
    /**
     * One part of the answer.
     *
     * @param lines   the facts, one per line, newest first
     * @param failure why the part is missing; empty when it was delivered
     */
    record Part(String title, List<String> lines, String failure) {
        public Part {
            lines = lines == null ? List.of() : List.copyOf(lines);
            failure = failure == null ? "" : failure;
        }
    }

    String provider();

    String label();

    /** @throws IllegalStateException when the provider is not set up at all */
    List<Part> facts(String symbol);
}
