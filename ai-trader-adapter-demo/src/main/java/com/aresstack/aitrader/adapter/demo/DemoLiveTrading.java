package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.application.port.QuoteRequestPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.QuoteCapabilities;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteResponse;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Synthetic LiveTrading quotes for UI development. Only non-binding requests are offered;
 * there is deliberately no acceptance. Quantities above 1,000 are rejected to show that path.
 */
public final class DemoLiveTrading implements QuoteRequestPort {
    public static final QuotePartner PARTNER_A = new QuotePartner("DEMO-MM-A", "Demo Market Maker A");
    public static final QuotePartner PARTNER_B = new QuotePartner("DEMO-MM-B", "Demo Emittent B");
    private static final BigDecimal REJECT_ABOVE = new BigDecimal("1000");

    private final Clock clock;
    private final Duration validity;
    private final AtomicLong sequence = new AtomicLong();

    public DemoLiveTrading() {
        this(Clock.systemUTC(), Duration.ofSeconds(15));
    }

    public DemoLiveTrading(Clock clock, Duration validity) {
        this.clock = clock;
        this.validity = validity;
    }

    @Override public QuoteCapabilities capabilities(Listing listing) {
        return new QuoteCapabilities(listing, List.of(PARTNER_A, PARTNER_B),
                Set.of(OrderDraft.Side.BUY, OrderDraft.Side.SELL), BigDecimal.ONE, new BigDecimal("100000"));
    }

    @Override public CompletableFuture<QuoteResponse> requestQuote(QuoteRequest request) {
        if (request.quantity().compareTo(REJECT_ABOVE) > 0) {
            return CompletableFuture.completedFuture(new QuoteResponse.Rejected(
                    "Demo: Kein Preis für Mengen über 1.000 Stück."));
        }
        Instant now = clock.instant();
        return CompletableFuture.completedFuture(new QuoteResponse.Offered(new TradeQuote(
                "DEMO-Q" + sequence.incrementAndGet(), request.partner(), price(request), request.listing().currency(),
                request.quantity(), now, now.plus(validity))));
    }

    /** Deterministic synthetic price around 100 with a spread depending on side and partner. */
    static BigDecimal price(QuoteRequest request) {
        int base = Math.floorMod(request.listing().id().value().hashCode(), 9000) + 1000;
        int spread = request.partner().equals(PARTNER_A) ? 5 : 8;
        int cents = request.side() == OrderDraft.Side.BUY ? base * 10 + spread : base * 10 - spread;
        return BigDecimal.valueOf(cents, 2).setScale(2, RoundingMode.UNNECESSARY);
    }
}
