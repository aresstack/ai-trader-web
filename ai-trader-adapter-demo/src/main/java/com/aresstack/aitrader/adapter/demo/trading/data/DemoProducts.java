package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.domain.Instrument;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

/**
 * Instruments of the demo market whose prices are no walks of their own but follow from the
 * prices of others: warrants and certificates on the listed shares, an index, a basket. There
 * can be thousands of them, so the market never lists them; it asks for one by its exact key, and
 * a text search for a share is not flooded with the products on it.
 */
public interface DemoProducts {
    DemoProducts NONE = key -> Optional.empty();

    /** The product with exactly this instrument id, WKN or ISIN. */
    Optional<Product> find(String key);

    /**
     * The end of a product, by its barrier or on its last day.
     *
     * @param at    the moment from which on nobody trades it any more
     * @param price what it was worth then
     */
    record End(Instant at, double price) {
    }

    interface Product {
        Instrument instrument();

        /** What the product depends on: pieces per id of a listed instrument, their sum is the price of the underlying. */
        Map<String, Double> parts();

        /** First day with a price. */
        LocalDate since();

        /** Middle prices on one trading day before the end of the product, one for each price of the underlying. */
        double[] prices(double[] underlying, LocalDate day);

        /** When the product ended or, seen from today, will have ended on its last day; empty while nothing of that is known. */
        default Optional<End> end() {
            return Optional.empty();
        }

        /** Half the spread at a middle price; negative for an instrument that is only calculated and has neither bid nor ask. */
        double halfSpread(double price);

        /** The instrument the product is made on; empty for an index or a basket. */
        default Optional<Instrument> underlying() {
            return Optional.empty();
        }

        /** The master data page of the product with the labels a provider page would show; empty when there is none. */
        default Map<String, String> sheet() {
            return Map.of();
        }
    }
}
