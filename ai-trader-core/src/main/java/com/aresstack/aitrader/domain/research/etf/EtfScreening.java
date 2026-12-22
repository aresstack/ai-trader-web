package com.aresstack.aitrader.domain.research.etf;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * The result of one screener run: every share class found with its relation to the profile and
 * its availability at the broker, plus what each source delivered. Rows keep the order of the
 * sources; a user sorts them, the screener does not.
 */
public record EtfScreening(EtfProfile profile, List<Row> rows, List<SourceReport> sources, Instant at) {
    /** How a source is connected; a link alone is no data integration. */
    public enum Access {
        AUTOMATIC("automatischer Abruf"), TABLE_IMPORT("Tabellenimport"), LINK_ONLY("nur externer Link");

        private final String label;

        Access(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum SourceStatus {
        /** Delivered a result now. */
        CURRENT,
        /** Failed or came back empty now; the rows are the last valid result. */
        LAST_VALID,
        /** Failed and no earlier result exists. */
        FAILED,
        /** Not connected in this environment. */
        NOT_CONNECTED
    }

    /** Whether a product can be traded through the broker. */
    public enum Tradability {
        /** The broker's search resolved the ISIN or WKN. */
        FOUND("bei comdirect gefunden"),
        /** The broker's search answered without this product. */
        NOT_FOUND("bei comdirect nicht gefunden"),
        /** The broker could not be asked. */
        UNCHECKED("nicht geprüft");

        private final String label;

        Tradability(String label) { this.label = label; }

        public String label() { return label; }
    }

    /**
     * @param hits  products the source delivered
     * @param asOf  moment the delivered rows were read; empty when nothing was ever read
     * @param note  reason of a failure or a remark of the source
     */
    public record SourceReport(String source, Access access, SourceStatus status, int hits, Optional<Instant> asOf, String note) {
        public SourceReport {
            asOf = asOf == null ? Optional.empty() : asOf;
            note = note == null ? "" : note;
        }

        public boolean delivered() {
            return status == SourceStatus.CURRENT || status == SourceStatus.LAST_VALID;
        }
    }

    public record Row(EtfProduct product, EtfMatch match, Tradability tradability) {
    }

    public EtfScreening {
        rows = rows == null ? List.of() : List.copyOf(rows);
        sources = sources == null ? List.of() : List.copyOf(sources);
    }

    public List<Row> rows(EtfMatch.Grade grade) {
        return rows.stream().filter(row -> row.match().grade() == grade).toList();
    }

    public Optional<Row> row(String isin) {
        return rows.stream().filter(row -> row.product().isin().equalsIgnoreCase(isin)).findFirst();
    }
}
