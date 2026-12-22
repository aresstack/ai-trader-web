package com.aresstack.aitrader.application.research.etf;

import java.util.List;

/**
 * A provider's own fund search asked for a text, e.g. the broker's public ETF finder. It answers
 * with rows as the provider states them; what a row does not state stays empty. Slow, and a
 * failure is thrown: the caller reports it as the failure of this source alone.
 */
public interface EtfSearchPort {
    /** Name of the source for reports and provenance, e.g. {@code comdirect-ETF-Suche}. */
    String name();

    /** Whether the search can be asked at all right now; {@link #note()} says why not. */
    default boolean available() {
        return true;
    }

    default String note() {
        return "";
    }

    List<EtfRawRow> find(String text);
}
