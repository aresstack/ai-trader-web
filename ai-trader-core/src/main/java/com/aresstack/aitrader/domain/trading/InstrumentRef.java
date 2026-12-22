package com.aresstack.aitrader.domain.trading;

import com.aresstack.aitrader.domain.Instrument;

/**
 * A stored reference to one instrument: enough to find it again and to show it, without the
 * provider's listing data. Underlying, derivative and venue stay separate identities; a WKN is a
 * search key, not an identity across providers.
 *
 * @param instrumentId the broker's instrument id; empty when only WKN or ISIN are known (e.g. an import row)
 */
public record InstrumentRef(String instrumentId, String wkn, String isin, String name) {
    public InstrumentRef {
        instrumentId = instrumentId == null ? "" : instrumentId;
        wkn = wkn == null ? "" : wkn.strip().toUpperCase(java.util.Locale.ROOT);
        isin = isin == null ? "" : isin.strip().toUpperCase(java.util.Locale.ROOT);
        name = name == null ? "" : name;
        if (instrumentId.isBlank() && wkn.isBlank() && isin.isBlank()) {
            throw new IllegalArgumentException("An instrument reference needs an id, a WKN or an ISIN.");
        }
    }

    public static InstrumentRef of(Instrument instrument) {
        return new InstrumentRef(instrument.id(), instrument.wkn(), instrument.isin(), instrument.name());
    }

    public static InstrumentRef ofWkn(String wkn, String name) {
        return new InstrumentRef("", wkn, "", name);
    }

    /** The strongest key available: ISIN, then WKN, then the broker id. */
    public String key() {
        return !isin.isEmpty() ? isin : !wkn.isEmpty() ? wkn : instrumentId;
    }

    /** Whether both references name the same instrument by any identifier both of them carry. */
    public boolean sameInstrument(InstrumentRef other) {
        if (other == null) return false;
        if (!isin.isEmpty() && !other.isin.isEmpty()) return isin.equals(other.isin);
        if (!wkn.isEmpty() && !other.wkn.isEmpty()) return wkn.equals(other.wkn);
        return !instrumentId.isEmpty() && instrumentId.equals(other.instrumentId);
    }

    public String label() {
        return name.isEmpty() ? key() : name;
    }
}
