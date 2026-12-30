package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.Instrument;

import java.time.LocalDate;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

/**
 * Whose dates concern a security: its own company, or that of a derivative's underlying. Finding the
 * underlying may take a product sheet, so the answer grows; {@link #onChange} tells when.
 */
public interface InstrumentLinks {
    /**
     * @param keys    ISINs and ticker symbols the calendar can look for
     * @param expiry  day the product ends; null for a share and for products without an end
     * @param product a derivative and not the share itself
     * @param settled nothing more is to be expected; false while the underlying is still being looked up
     */
    record Link(Set<String> keys, LocalDate expiry, boolean product, boolean settled) {
        public Link {
            keys = keys == null ? Set.of() : Set.copyOf(keys);
        }
    }

    /** What is known now; never blocks. */
    Link of(Instrument instrument);

    AutoCloseable onChange(Runnable listener);

    /** Every security stands for itself; for places without product data. */
    static InstrumentLinks direct() {
        return new InstrumentLinks() {
            @Override public Link of(Instrument instrument) { return new Link(keys(instrument), null, false, true); }
            @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
        };
    }

    /** ISIN and symbol of the security itself. */
    static Set<String> keys(Instrument instrument) {
        Set<String> keys = new LinkedHashSet<>();
        if (instrument == null) return keys;
        for (String text : new String[]{instrument.isin(), instrument.symbol()}) {
            if (text != null && !text.isBlank()) keys.add(text.strip().toUpperCase(Locale.ROOT));
        }
        return keys;
    }
}
