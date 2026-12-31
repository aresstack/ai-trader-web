package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.domain.news.ExternalNewsItem;

import java.time.Instant;
import java.util.List;

/**
 * An additional news source next to the broker's feed. Implementations keep the provider format
 * to themselves and throw an exception with a readable message when the source cannot be read.
 */
public interface ExternalNewsPort {
    /** Stable id, e.g. {@code "finviz"}; stored with every item. */
    String provider();

    /** Name shown in filters and status lines, e.g. {@code "Finviz"}. */
    String label();

    /** How the source is read; shown to the user so a manual import is not mistaken for a live feed. */
    default String accessNote() {
        return "";
    }

    /**
     * Whether it answers only a few questions a day or lets the next one wait. It is then asked about a single security
     * only for somebody who waits for that one, never for a whole list of them.
     */
    default boolean scarce() {
        return false;
    }

    /** General market news and blogs. */
    List<ExternalNewsItem> marketNews(Instant now);

    /** News the source lists for one ticker symbol. */
    List<ExternalNewsItem> companyNews(String symbol, Instant now);

    /**
     * Thrown when the user has switched the asked list off. Unlike a failed read, nothing of an
     * earlier state is shown then.
     */
    final class SwitchedOff extends IllegalStateException {
        public SwitchedOff(String message) {
            super(message);
        }
    }

    /** A source that is not set up: every call fails with the given reason. */
    static ExternalNewsPort unavailable(String provider, String label, String reason) {
        return new ExternalNewsPort() {
            @Override public String provider() { return provider; }
            @Override public String label() { return label; }
            @Override public List<ExternalNewsItem> marketNews(Instant now) { throw new IllegalStateException(reason); }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) {
                throw new IllegalStateException(reason);
            }
        };
    }
}
