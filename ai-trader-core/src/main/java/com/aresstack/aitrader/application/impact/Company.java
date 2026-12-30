package com.aresstack.aitrader.application.impact;

import java.util.List;

/**
 * A listed company as the impact chain sees it.
 *
 * @param industries codes, main business first; empty when nobody knows what it does
 * @param home       ISO code of the country its business is run from
 * @param market     where its share is at home
 * @param size       1 known worldwide, 2 large, 3 small
 */
public record Company(String isin, String name, List<String> industries, String home, Market market, int size) {
    /** Where the share is traded at home, which decides the currency and the index it is compared with. */
    public enum Market {
        US("USA"), DE("Deutschland"), EU("Europa");

        private final String label;

        Market(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public Company {
        industries = List.copyOf(industries);
    }

    /** The main business; empty when unknown. */
    public String main() {
        return industries.isEmpty() ? "" : industries.get(0);
    }

    public boolean american() {
        return market == Market.US;
    }
}
