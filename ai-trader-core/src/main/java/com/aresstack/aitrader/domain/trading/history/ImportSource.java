package com.aresstack.aitrader.domain.trading.history;

import java.time.Instant;
import java.util.Objects;

/**
 * Where imported rows came from. The checksum identifies the file content, so importing the same
 * file again adds nothing.
 *
 * @param sha256          checksum of the file content
 * @param importerVersion version of the reader that parsed it
 * @param charset         character set the reader detected
 */
public record ImportSource(Kind kind, String fileName, String sha256, String importerVersion, String charset,
                           Instant importedAt) {
    /** The two export types of the broker; each has its own reader and its own sign convention. */
    public enum Kind {
        /** Turnover overview of the depot. */
        TURNOVER_OVERVIEW("Umsatzübersicht"),
        /** Tax detail view with the reported tax result per sale. */
        TAX_DETAIL("Steuerliche Detailansicht");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public ImportSource {
        Objects.requireNonNull(kind, "kind");
        fileName = fileName == null ? "" : fileName;
        Objects.requireNonNull(sha256, "sha256");
        importerVersion = importerVersion == null ? "" : importerVersion;
        charset = charset == null ? "" : charset;
    }
}
