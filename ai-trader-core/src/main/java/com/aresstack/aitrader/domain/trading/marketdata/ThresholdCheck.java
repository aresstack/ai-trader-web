package com.aresstack.aitrader.domain.trading.marketdata;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * Whether a move against the previous close has reached a threshold, told apart by how firm the
 * evidence is. An indication can raise attention early; only a venue quote confirms.
 *
 * @param thresholdPercent signed threshold, e.g. -2 for "down at least two percent"
 * @param lines            one line per source with its move, best source first
 */
public record ThresholdCheck(BigDecimal thresholdPercent, Status status, List<Line> lines) {
    public enum Status {
        /** A current venue quote has reached the threshold. */
        CONFIRMED("erreicht, durch Handelsplatzkurs bestätigt"),
        /** Only indications or derived values have reached it. */
        INDICATED("möglicherweise erreicht, Bestätigung durch Handelsplatzkurs ausstehend"),
        NOT_REACHED("nicht erreicht"),
        UNKNOWN("nicht beurteilbar");

        private final String label;

        Status(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** One source's move against the previous close. */
    public record Line(String sourceLabel, PriceKind kind, PriceGrade grade, BigDecimal changePercent, boolean reached) {
    }

    public ThresholdCheck {
        Objects.requireNonNull(thresholdPercent, "thresholdPercent");
        Objects.requireNonNull(status, "status");
        lines = lines == null ? List.of() : List.copyOf(lines);
    }
}
