package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** The underlying's own quotes at every venue the data supply lists for it. */
final class VenueQuoteSource implements PriceSource {
    private static final BigDecimal TWO = BigDecimal.valueOf(2);
    /** A venue that has not answered by then counts as silent; the prices of the others are not held up any longer. */
    private static final Duration PATIENCE = Duration.ofSeconds(4);
    private final TradingData data;
    private final Duration patience;

    VenueQuoteSource(TradingData data) {
        this(data, PATIENCE);
    }

    VenueQuoteSource(TradingData data, Duration patience) {
        this.data = data;
        this.patience = patience;
    }

    @Override public String id() {
        return "venues";
    }

    /** Asks all venues at the same time: a share trades at up to twenty of them, and one after the other they take seconds. */
    @Override public List<PriceCandidate> candidates(UnderlyingRequest request) {
        if (request.instrument() == null) return List.of();
        List<Listing> listings = data.listings(request.instrument());
        long end = System.nanoTime() + patience.toNanos();
        List<CompletableFuture<QuoteSnapshot>> answers = listings.stream()
                .map(listing -> CompletableFuture.supplyAsync(() -> data.quote(listing), question -> Thread.ofVirtual().name("venue-quote").start(question))).toList();
        List<PriceCandidate> result = new ArrayList<>();
        for (int i = 0; i < listings.size(); i++) result.add(candidate(listings.get(i), quote(listings.get(i), answers.get(i), end)));
        return result;
    }

    /** A question nobody waits for any longer ends by itself. It is not interrupted, for it shares one connection with all others. */
    private static QuoteSnapshot quote(Listing listing, CompletableFuture<QuoteSnapshot> answer, long end) {
        try {
            return answer.get(Math.max(1, end - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException silent) {
            return QuoteSnapshot.unavailable(listing, "Der Handelsplatz antwortet nicht.");
        } catch (ExecutionException failed) {
            return QuoteSnapshot.unavailable(listing, "Kurs nicht lesbar: " + failed.getCause().getMessage());
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
            return QuoteSnapshot.unavailable(listing, "Abfrage abgebrochen.");
        }
    }

    static PriceCandidate candidate(Listing listing, QuoteSnapshot quote) {
        String id = "venue:" + listing.id().value();
        String label = listing.toString();
        Sourced<BigDecimal> bid = quote.bid();
        Sourced<BigDecimal> ask = quote.ask();
        Sourced<BigDecimal> last = quote.last();
        boolean twoSided = positive(bid) && positive(ask) && ask.value().compareTo(bid.value()) >= 0;
        if (twoSided) {
            DataQuality quality = worse(bid.quality(), ask.quality());
            BigDecimal mid = bid.value().add(ask.value()).divide(TWO, Math.max(bid.value().scale(), ask.value().scale()) + 1, RoundingMode.HALF_UP);
            boolean tradable = bid.quality() == DataQuality.LIVE && ask.quality() == DataQuality.LIVE
                    || bid.quality() == DataQuality.FIXTURE && ask.quality() == DataQuality.FIXTURE;
            return new PriceCandidate(id, label, PriceKind.VENUE_QUOTE, mid, bid.value(), ask.value(), listing.currency(),
                    older(bid.asOf(), ask.asOf()), quality, longer(bid.delay(), ask.delay()), tradable, null, "", true,
                    join(bid.note(), ask.note()));
        }
        if (positive(last)) {
            return new PriceCandidate(id, label + " (letzter Kurs)", PriceKind.VENUE_QUOTE, last.value(), null, null, listing.currency(),
                    last.asOf(), last.quality(), last.delay(), false, null, "", true,
                    join("Keine beidseitige Quote; letzter gehandelter Kurs.", last.note()));
        }
        String reason = join(bid.note(), join(ask.note(), last.note()));
        return PriceCandidate.unavailable(id, label, PriceKind.VENUE_QUOTE, null, reason.isEmpty() ? "Kein Kurs geliefert." : reason);
    }

    private static boolean positive(Sourced<BigDecimal> value) {
        return value.available() && value.value().signum() > 0;
    }

    /** The worse of two qualities by how far they can be trusted as current. */
    static DataQuality worse(DataQuality a, DataQuality b) {
        return order(a) >= order(b) ? a : b;
    }

    private static int order(DataQuality quality) {
        return switch (quality) {
            case LIVE -> 0;
            case FIXTURE, SIMULATED -> 1;
            case DELAYED -> 2;
            case MANUAL, MODEL -> 3;
            case STALE -> 4;
            case UNAVAILABLE -> 5;
        };
    }

    static Instant older(Instant a, Instant b) {
        if (a == null || b == null) return null;
        return a.isBefore(b) ? a : b;
    }

    static Duration longer(Duration a, Duration b) {
        if (a == null || b == null) return null;
        return a.compareTo(b) >= 0 ? a : b;
    }

    static String join(String a, String b) {
        if (a == null || a.isBlank()) return b == null ? "" : b;
        if (b == null || b.isBlank() || b.equals(a)) return a;
        return a + " " + b;
    }
}
