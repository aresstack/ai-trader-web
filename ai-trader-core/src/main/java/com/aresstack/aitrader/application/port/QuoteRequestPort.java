package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.livetrading.QuoteCapabilities;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteResponse;

import java.util.concurrent.CompletableFuture;

/**
 * Non-binding LiveTrading price requests. This port deliberately has no way to accept a quote:
 * binding acceptance lives in {@link QuoteAcceptancePort} so a quote request alone can never
 * buy or sell anything.
 */
public interface QuoteRequestPort {
    QuoteCapabilities capabilities(Listing listing);

    /** Ask for a price; the future may never complete, the caller applies its own timeout. */
    CompletableFuture<QuoteResponse> requestQuote(QuoteRequest request);

    /** No LiveTrading available, e.g. for brokers whose quote interface is not verified. */
    static QuoteRequestPort unavailable() {
        return new QuoteRequestPort() {
            @Override public QuoteCapabilities capabilities(Listing listing) {
                return QuoteCapabilities.none(listing);
            }
            @Override public CompletableFuture<QuoteResponse> requestQuote(QuoteRequest request) {
                return CompletableFuture.failedFuture(
                        new UnsupportedOperationException("LiveTrading ist nicht verfügbar."));
            }
        };
    }
}
