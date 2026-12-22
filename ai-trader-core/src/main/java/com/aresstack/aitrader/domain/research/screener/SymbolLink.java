package com.aresstack.aitrader.domain.research.screener;

import java.util.Locale;
import java.util.Objects;

/**
 * Assignment of a screener symbol to an instrument of the broker.
 *
 * @param listingKey   symbol and exchange of the screener row, see {@link ScreenerRow#listingKey()}
 * @param instrumentId the broker's instrument id
 * @param origin       how the assignment came about
 */
public record SymbolLink(String listingKey, String instrumentId, String name, String isin, String wkn, Origin origin) {
    public enum Origin {
        MANUAL("manuell zugeordnet"), SYMBOL("über Symbol zugeordnet"), INDEX("über Indexmitgliedschaft zugeordnet"),
        NAME("über Symbol und Name zugeordnet");

        private final String label;

        Origin(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public SymbolLink {
        Objects.requireNonNull(listingKey, "listingKey");
        if (instrumentId == null || instrumentId.isBlank()) throw new IllegalArgumentException("instrumentId is required.");
        listingKey = listingKey.toUpperCase(Locale.ROOT);
        name = name == null ? "" : name;
        isin = isin == null ? "" : isin;
        wkn = wkn == null ? "" : wkn;
        origin = origin == null ? Origin.MANUAL : origin;
    }
}
