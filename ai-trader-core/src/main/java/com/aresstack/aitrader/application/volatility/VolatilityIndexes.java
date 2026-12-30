package com.aresstack.aitrader.application.volatility;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * The indexes that state the expected fluctuation of another index. Whether the broker delivers one shows when its days
 * are asked for; without them the warrants on the index answer instead.
 */
public final class VolatilityIndexes {
    /** The time ahead all of them are about. */
    public static final int DAYS = 30;

    /**
     * @param isin       ISIN of the volatility index
     * @param underlying ISIN of the index whose fluctuation it states
     */
    public record Entry(String isin, String name, String underlying, String underlyingName) {
    }

    private static final List<Entry> ALL = List.of(
            // Listed in the broker's own index overview.
            new Entry("DE000A0DMX99", "VDAX-New", "DE0008469008", "DAX"),
            // Not listed there; the broker may still know them by their ISIN.
            new Entry("DE000A0C3QF1", "VSTOXX", "EU0009658145", "EURO STOXX 50"),
            new Entry("US12497K1007", "VIX", "US6488151084", "S&P 500"),
            new Entry("US12497K1007", "VIX", "US78378X1072", "S&P 500"));

    private VolatilityIndexes() {
    }

    /** The volatility index of an index; empty for everything else. */
    public static Optional<Entry> of(String isin) {
        return find(isin, true);
    }

    /** What a volatility index is about; empty for everything else. */
    public static Optional<Entry> itself(String isin) {
        return find(isin, false);
    }

    private static Optional<Entry> find(String isin, boolean underlying) {
        String key = isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
        return ALL.stream().filter(entry -> (underlying ? entry.underlying() : entry.isin()).equals(key)).findFirst();
    }
}
