package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.time.LocalDate;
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

    /** The company whose reports move a security, by ISIN and US ticker as far as they are known now; never blocks. */
    default EventSubject company(Instrument instrument) {
        return EventSubject.company(instrument.isin().isBlank() ? instrument.symbol() : "", instrument.isin(), instrument.name());
    }

    /** Every security stands for itself; for places without product data. */
    static InstrumentLinks direct() {
        return new InstrumentLinks() {
            @Override public Link of(Instrument instrument) { return new Link(keys(instrument), null, false, true); }
            @Override public AutoCloseable onChange(Runnable listener) { return () -> { }; }
        };
    }

    /**
     * The ISIN of the security itself. A broker's short symbol is the one of the German exchange, where it can
     * mean another company than in New York; it is used only when there is nothing else.
     */
    static Set<String> keys(Instrument instrument) {
        if (instrument == null) return Set.of();
        String key = instrument.isin().isBlank() ? instrument.symbol() : instrument.isin();
        return key.isBlank() ? Set.of() : Set.of(key.strip().toUpperCase(Locale.ROOT));
    }
}
