package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.trading.data.QuoteReading;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.depth.BookSide;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * One row of the venue comparison: the listing and what its own ticker delivered.
 *
 * @param snapshot  last snapshot of this listing; empty until the venue delivered something
 * @param freshness evaluated against the comparison's clock and freshness window
 * @param error     message of a failed subscription; empty otherwise
 */
public record VenueQuote(Listing listing, Optional<MarketDataSnapshot> snapshot,
                         Freshness freshness, Optional<String> error) {
    public VenueQuote {
        Objects.requireNonNull(listing, "listing");
        snapshot = snapshot == null ? Optional.empty() : snapshot;
        Objects.requireNonNull(freshness, "freshness");
        error = error == null ? Optional.empty() : error;
    }

    /** What one venue has sent, judged at this moment: for a window that shows a single venue. */
    public static VenueQuote of(Listing listing, MarketDataSnapshot snapshot, Instant now) {
        return new VenueQuote(listing, Optional.ofNullable(snapshot), Freshness.WAITING, Optional.empty()).at(now, ExchangeComparison.DEFAULT_STALE_AFTER);
    }

    static VenueQuote waiting(Listing listing) {
        return new VenueQuote(listing, Optional.empty(), Freshness.WAITING, Optional.empty());
    }

    public String venue() {
        return listing.venue();
    }

    public String currency() {
        return listing.currency();
    }

    /** The bid; empty when there is none, or when only orders without a limit wait there ({@link #unpriced}). */
    public Optional<Quote> bid() {
        return snapshot.flatMap(MarketDataSnapshot::bid).filter(VenueQuote::priced);
    }

    /** The ask; empty when there is none, or when only orders without a limit wait there ({@link #unpriced}). */
    public Optional<Quote> ask() {
        return snapshot.flatMap(MarketDataSnapshot::ask).filter(VenueQuote::priced);
    }

    /** Whether one side holds nothing but orders without a limit, as at Xetra outside its trading: the provider then sends a price of zero. */
    public boolean unpriced(BookSide side) {
        return snapshot.flatMap(side == BookSide.BID ? MarketDataSnapshot::bid : MarketDataSnapshot::ask).filter(quote -> !priced(quote)).isPresent();
    }

    private static boolean priced(Quote quote) {
        return quote.price().signum() > 0;
    }

    public Optional<Quote> last() {
        return snapshot.flatMap(MarketDataSnapshot::last);
    }

    public Optional<String> quality() {
        return snapshot.map(MarketDataSnapshot::quality);
    }

    /** Ask minus bid; only when both sides are quoted. */
    public Optional<BigDecimal> spread() {
        if (bid().isEmpty() || ask().isEmpty()) return Optional.empty();
        return Optional.of(ask().get().price().subtract(bid().get().price()));
    }

    /** Spread relative to the mid price in percent; currency-independent and comparable across venues. */
    public Optional<BigDecimal> spreadPercent() {
        if (spread().isEmpty()) return Optional.empty();
        BigDecimal mid = bid().get().price().add(ask().get().price())
                .divide(BigDecimal.valueOf(2), MathContext.DECIMAL64);
        if (mid.signum() <= 0) return Optional.empty();
        return Optional.of(spread().get().multiply(BigDecimal.valueOf(100))
                .divide(mid, 4, RoundingMode.HALF_UP));
    }

    /** Change of the last price against the venue's own close of the day before, in percent; empty when one of them is missing. */
    public Optional<BigDecimal> changePercent() {
        Optional<BigDecimal> before = snapshot.flatMap(MarketDataSnapshot::previousClose).filter(price -> price.signum() > 0);
        if (before.isEmpty() || last().isEmpty()) return Optional.empty();
        return Optional.of(last().get().price().subtract(before.get()).multiply(BigDecimal.valueOf(100)).divide(before.get(), 4, RoundingMode.HALF_UP));
    }

    /** Newest exchange time among last, bid and ask; empty when the venue sent no times. */
    public Optional<Instant> quoteTime() {
        return Stream.of(last(), bid(), ask()).flatMap(Optional::stream)
                .map(Quote::time).filter(Objects::nonNull).max(Instant::compareTo);
    }

    /** Re-evaluate the freshness for the given moment; the data itself stays untouched. */
    VenueQuote at(Instant now, Duration staleAfter) {
        return new VenueQuote(listing, snapshot, evaluate(snapshot, error, now, staleAfter), error);
    }

    static Freshness evaluate(Optional<MarketDataSnapshot> snapshot, Optional<String> error,
                              Instant now, Duration staleAfter) {
        if (error.isPresent()) return Freshness.FAILED;
        if (snapshot.isEmpty()) return Freshness.WAITING;
        MarketDataSnapshot value = snapshot.get();
        Instant reference = Stream.of(value.last(), value.bid(), value.ask()).flatMap(Optional::stream)
                .map(Quote::time).filter(Objects::nonNull).max(Instant::compareTo)
                .orElse(value.receivedAt());
        boolean delayed = delayed(value.quality());
        // A venue that hands out its prices late has none that is younger.
        if (Duration.between(reference, now).compareTo(delayed ? staleAfter.plus(QuoteReading.USUAL_DELAY) : staleAfter) > 0) return Freshness.STALE;
        return delayed ? Freshness.DELAYED : Freshness.CURRENT;
    }

    /** Provider qualities such as "delayed", "DLY" or "verzögert". */
    public static boolean delayed(String quality) {
        String text = quality == null ? "" : quality.toLowerCase(Locale.ROOT);
        return text.contains("delay") || text.equals("dly") || text.contains("verz");
    }
}
