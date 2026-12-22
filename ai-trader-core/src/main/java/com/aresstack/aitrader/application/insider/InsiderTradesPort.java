package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.domain.insider.InsiderTransaction;

import java.util.List;

/** A source of published insider reports. Implementations throw an exception with a readable message. */
public interface InsiderTradesPort {
    /** Stable id of the source, e.g. {@code "sec"}. */
    String provider();

    /** Name shown to the user, e.g. {@code "SEC EDGAR"}. */
    String label();

    /** How the source is read; shown in the panel. */
    default String accessNote() {
        return "";
    }

    /**
     * Report lines for one ticker symbol, including corrections and announced sales as far as the
     * source has them.
     *
     * @param knownFilingIds reports the caller already holds; the source may leave them out to save requests
     */
    List<InsiderTransaction> load(String symbol, java.util.Set<String> knownFilingIds);

    static InsiderTradesPort unavailable(String reason) {
        return new InsiderTradesPort() {
            @Override public String provider() { return "none"; }
            @Override public String label() { return "keine Quelle"; }
            @Override public List<InsiderTransaction> load(String symbol, java.util.Set<String> known) { throw new IllegalStateException(reason); }
        };
    }
}
