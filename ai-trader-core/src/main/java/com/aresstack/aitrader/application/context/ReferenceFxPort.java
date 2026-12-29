package com.aresstack.aitrader.application.context;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * A publisher of official exchange rates, fixed once a day. Such a rate is no live price: whoever shows it
 * names its day. Implementations throw an {@link IllegalStateException} with a readable message when the
 * source cannot be read or does not publish the pair.
 */
public interface ReferenceFxPort {
    /**
     * @param day   the day the rate was fixed for
     * @param value units of {@code quote} for one unit of {@code base}
     */
    record Rate(String base, String quote, LocalDate day, BigDecimal value) {
    }

    /** Name shown to the reader, e.g. "Referenzkurs der EZB". */
    String label();

    /** The notice the publisher asks for when its figures are shown; empty when it asks for none. */
    default String notice() {
        return "";
    }

    /** The newest published rate of the pair, e.g. {@code latest("EUR", "USD")}. */
    Rate latest(String base, String quote);
}
