package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A lower price that is no loss: the dividend was paid out, or each share was split into several.
 *
 * @param day     first trading day at the lower price
 * @param percent the part of the change it accounts for, in percentage points, negative
 * @param detail  e.g. "0,48 USD je Aktie" or "4 : 1"
 * @param certain true when a source states it; false when only the prices look like it
 */
public record PriceAdjustment(Kind kind, LocalDate day, double percent, String detail, boolean certain) {
    public enum Kind {
        DIVIDEND("Dividendenabschlag"),
        SPLIT("Aktiensplit");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Share of a fall from which on the adjustment is its explanation. */
    private static final double MOST = 0.6;

    public PriceAdjustment {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(day, "day");
        detail = detail == null ? "" : detail.strip();
    }

    /** True when the fall is mostly this adjustment and hardly a loss at all. */
    public boolean explains(double totalPercent) {
        return totalPercent < 0 && percent <= totalPercent * MOST;
    }
}
