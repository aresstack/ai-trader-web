package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.SecurityForm;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Whose dates concern a security: its own company, or that of a derivative's underlying. Finding the
 * underlying may take a product sheet, so the answer grows; {@link #onChange} tells when.
 */
public interface InstrumentLinks {
    /** ISINs of commodities, of European indexes and currencies, and of international bonds. */
    List<String> NO_COMPANY = List.of("XC", "EU", "XS");

    /**
     * @param keys    ISINs and ticker symbols the calendar can look for
     * @param expiry  day the product ends; null for a share and for products without an end
     * @param product a derivative and not the share itself
     * @param settled nothing more is to be expected for now; false while the underlying or a ticker is still being looked up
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

    /**
     * Whether a company that publishes reports is behind the security. An index, a fund, gold or a currency has none,
     * and neither has a product on them. True as long as it is not known what moves a product.
     */
    default boolean reports(Instrument instrument) {
        return share(instrument) || SecurityForm.of(instrument) == SecurityForm.DERIVATIVE;
    }

    /** Whether a security is the share of a company. One of an unknown kind counts as a share unless its ISIN speaks against it. */
    static boolean share(Instrument instrument) {
        if (SecurityForm.of(instrument) != SecurityForm.STOCK) return false;
        String isin = instrument.isin().strip().toUpperCase(Locale.ROOT);
        return NO_COMPANY.stream().noneMatch(isin::startsWith);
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
