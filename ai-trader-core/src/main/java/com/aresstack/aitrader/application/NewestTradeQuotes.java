package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Comparator;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/**
 * Quotes whose last trade is checked against the provider's own list of trades.
 *
 * <p>The provider answers from more than one server. One of them has been seen to keep the quote
 * of an earlier day as the current one (last trade, day's figures, bid and ask), with nothing
 * pushed, while its list of trades was up to date. A watchlist then shows an old close as the
 * price. So a quote whose last trade is not fresh is compared with the newest trade of the list:
 * where that one is newer, it is the last trade. If it is of a later day, the old last trade is
 * the close the change counts from, and the old day's open, high, low, volume, bid and ask are
 * left out instead of being shown as today's. Nothing is invented: every figure is the provider's.
 */
public final class NewestTradeQuotes implements MarketDataPort {
    /** A last trade older than this is compared with the list of trades. */
    static final Duration NOT_FRESH = Duration.ofMinutes(2);
    /** How far back the newest trade is looked for: over a long weekend with holidays. */
    private static final int DAYS_BACK = 7;
    /** Above the adapter's small windows, which are asked again every few seconds; one per row would be too much. */
    static final int LIMIT = 200;

    private final MarketDataPort quotes;
    private final TickHistoryPort trades;
    private final Clock clock;
    private final ZoneId zone;
    private final Executor elsewhere;

    public NewestTradeQuotes(MarketDataPort quotes, TickHistoryPort trades) {
        this(quotes, trades, Clock.systemUTC(), ZoneId.systemDefault(),
                task -> Thread.ofVirtual().name("newest-trade").start(task));
    }

    NewestTradeQuotes(MarketDataPort quotes, TickHistoryPort trades, Clock clock, ZoneId zone, Executor elsewhere) {
        this.quotes = quotes;
        this.trades = trades;
        this.clock = clock;
        this.zone = zone;
        this.elsewhere = elsewhere;
    }

    @Override public MarketDataSnapshot load(Listing listing) {
        return quotes.load(listing);
    }

    @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate,
            Consumer<Throwable> onError) {
        return quotes.subscribeDepth(listing, levels, onUpdate, onError);
    }

    @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
        var reader = new Reader(listing, onSnapshot);
        Subscription quote = quotes.subscribe(listing, reader::quote, onError);
        return () -> {
            try { reader.close(); } finally { quote.close(); }
        };
    }

    private final class Reader {
        private final Listing listing;
        private final Consumer<MarketDataSnapshot> receive;
        private MarketDataSnapshot quote;
        private TradeTick newest;
        private MarketDataSnapshot sent;
        private Subscription following;
        private boolean asked;
        private boolean closed;

        Reader(Listing listing, Consumer<MarketDataSnapshot> receive) {
            this.listing = listing;
            this.receive = receive;
        }

        synchronized void quote(MarketDataSnapshot snapshot) {
            if (closed) return;
            quote = snapshot;
            Instant traded = snapshot.last().map(Quote::time).orElse(null);
            if (!asked && traded != null && traded.isBefore(clock.instant().minus(NOT_FRESH))) {
                asked = true;
                // Not inside the callback of the quote stream.
                elsewhere.execute(this::follow);
            }
            send();
        }

        private void follow() {
            Instant start = LocalDate.now(clock.withZone(zone)).minusDays(DAYS_BACK).atStartOfDay(zone).toInstant();
            Subscription created;
            try {
                // Without the list of trades the quote stays as the provider sent it.
                created = trades.subscribe(listing, new TickHistoryRequest(start, LIMIT), this::trades, failure -> { });
            } catch (RuntimeException unavailable) {
                return;
            }
            boolean late;
            synchronized (this) {
                late = closed;
                if (!late) following = created;
            }
            if (late) close(created);
        }

        synchronized void trades(TickHistorySnapshot snapshot) {
            if (closed) return;
            TradeTick latest = snapshot.ticks().stream().max(Comparator.comparing(TradeTick::time)).orElse(null);
            if (latest == null || (newest != null && !latest.time().isAfter(newest.time()))) return;
            newest = latest;
            send();
        }

        private void send() {
            MarketDataSnapshot current = current();
            if (current == null || sameFigures(current, sent)) return;
            sent = current;
            receive.accept(current);
        }

        /** The quote as it is, or with the newest trade where the quote's own last trade is older. */
        private MarketDataSnapshot current() {
            if (quote == null) return null;
            Quote last = quote.last().orElse(null);
            if (newest == null || last == null || last.time() == null || !newest.time().isAfter(last.time())) return quote;
            Optional<Quote> trade = Optional.of(new Quote(newest.price(), newest.size(), newest.time()));
            LocalDate day = newest.time().atZone(zone).toLocalDate();
            if (last.time().atZone(zone).toLocalDate().isBefore(day)) {
                // The quote is of an earlier day: its last trade is the close before, the rest is not of today.
                return new MarketDataSnapshot(listing, quote.quality(), trade, ofDay(quote.bid(), day), ofDay(quote.ask(), day),
                        Optional.of(last.price()), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        quote.receivedAt());
            }
            BigDecimal price = newest.price();
            return new MarketDataSnapshot(listing, quote.quality(), trade, quote.bid(), quote.ask(), quote.previousClose(),
                    quote.open(), quote.high().map(price::max), quote.low().map(price::min), quote.dayVolume(), quote.receivedAt());
        }

        private Optional<Quote> ofDay(Optional<Quote> side, LocalDate day) {
            return side.filter(value -> value.time() != null && !value.time().atZone(zone).toLocalDate().isBefore(day));
        }

        void close() {
            Subscription last;
            synchronized (this) {
                closed = true;
                last = following;
                following = null;
            }
            close(last);
        }

        private static void close(Subscription subscription) {
            if (subscription == null) return;
            try {
                subscription.close();
            } catch (RuntimeException ignored) {
                // A stream that cannot be let go of delivers to a closed reader, which ignores it.
            }
        }
    }

    /** The same quote again, apart from when it was received. */
    private static boolean sameFigures(MarketDataSnapshot one, MarketDataSnapshot other) {
        return other != null && one.quality().equals(other.quality()) && one.last().equals(other.last())
                && one.bid().equals(other.bid()) && one.ask().equals(other.ask())
                && one.previousClose().equals(other.previousClose()) && one.open().equals(other.open())
                && one.high().equals(other.high()) && one.low().equals(other.low())
                && one.dayVolume().equals(other.dayVolume());
    }
}
