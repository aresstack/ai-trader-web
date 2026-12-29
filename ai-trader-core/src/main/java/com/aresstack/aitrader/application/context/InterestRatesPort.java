package com.aresstack.aitrader.application.context;

import com.aresstack.aitrader.domain.context.RateQuote;

import java.util.List;

/**
 * A publisher of interest rates. Implementations keep the provider format to themselves and throw an
 * {@link IllegalStateException} with a readable message when the source cannot be read.
 */
public interface InterestRatesPort {
    /** Stable id, e.g. {@code "us-treasury"}. */
    String provider();

    /** Name shown to the reader, e.g. "US-Finanzministerium". */
    String label();

    /** The notice the publisher asks for when its figures are shown; empty when it asks for none. */
    default String notice() {
        return "";
    }

    /**
     * The rates of the last published days, newest day first within each rate.
     *
     * @param days how many published days per rate, at least one
     */
    List<RateQuote> recent(int days);
}
