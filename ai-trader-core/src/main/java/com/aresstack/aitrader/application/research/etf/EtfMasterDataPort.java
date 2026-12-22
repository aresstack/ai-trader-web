package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;

import java.util.List;
import java.util.Map;

/**
 * Reads the master data of share classes by ISIN from a source that states them, e.g. the
 * broker's public fund pages. Reading is slow, so the caller asks for several at once and keeps
 * the answers.
 */
public interface EtfMasterDataPort {
    /**
     * @param facts    what was read, by ISIN; a share class whose page stated nothing is missing
     * @param failures why a share class could not be read, by ISIN
     */
    record Batch(Map<String, EtfMasterFacts> facts, Map<String, String> failures) {
        public Batch {
            facts = Map.copyOf(facts);
            failures = Map.copyOf(failures);
        }
    }

    /** Name of the source for reports and provenance, e.g. {@code comdirect-Stammdaten}. */
    String name();

    /** Whether the source can be asked at all right now; {@link #note()} says why not. */
    default boolean available() {
        return true;
    }

    default String note() {
        return "";
    }

    /** Read the given share classes; one that fails does not stop the others. */
    Batch read(List<String> isins);

    /** A source that is never asked. */
    static EtfMasterDataPort none(String reason) {
        return new EtfMasterDataPort() {
            @Override public String name() { return "Stammdaten"; }
            @Override public boolean available() { return false; }
            @Override public String note() { return reason; }
            @Override public Batch read(List<String> isins) { return new Batch(Map.of(), Map.of()); }
        };
    }
}
