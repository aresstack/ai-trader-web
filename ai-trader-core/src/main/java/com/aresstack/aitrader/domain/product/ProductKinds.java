package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.Instrument;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tells from the provider's category whether a security stands for itself or follows another one. The one place
 * for this question; a category nobody knows answers both with no.
 */
public final class ProductKinds {
    private static final Set<String> ITSELF = Set.of("aktie", "index", "fonds", "anleihe", "referenzinstrument", "spot", "etf");
    private static final Set<String> DERIVED = Set.of("optionsschein", "mini-future", "strukturiertes produkt", "option", "future",
            "bezugs-/optionsrecht", "swap", "forward");
    /** Parts of longer category names, e.g. "Discount-Zertifikat" or "Turbo-Optionsschein". */
    private static final List<String> DERIVED_WORDS = List.of("optionsschein", "zertifikat", "warrant", "certificate", "knock-out", "turbo",
            "hebelprodukt", "aktienanleihe");

    private ProductKinds() {
    }

    /** A share, an index, a fund, a bond or a currency: its price is its own. */
    public static boolean itself(Instrument instrument) {
        return instrument != null && (ITSELF.contains(type(instrument)) || type(instrument).isEmpty() && instrument.isIndex());
    }

    /** A warrant, a knock-out, a certificate or another product whose price follows a different security. */
    public static boolean derived(Instrument instrument) {
        if (instrument == null) return false;
        String type = type(instrument);
        return DERIVED.contains(type) || DERIVED_WORDS.stream().anyMatch(type::contains);
    }

    private static String type(Instrument instrument) {
        return instrument.type().strip().toLowerCase(Locale.ROOT);
    }
}
