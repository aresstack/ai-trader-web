package demo.ui.fx.account;

import com.aresstack.aitrader.application.today.cards.TodayInstruments;
import com.aresstack.aitrader.application.today.cards.TodayQuotes;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.util.Duration;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** The prices of what open orders wait for, followed only while their list is on screen. Used on the JavaFX thread. */
public final class OrderPrices implements AutoCloseable {
    private static final AtomicInteger READERS = new AtomicInteger();

    /**
     * What one order waits for.
     *
     * @param listing the venue it lies at; null when only the security is known
     */
    public record Wanted(String order, String instrument, Listing listing) {
    }

    private final TodayQuotes quotes;
    private final TodayInstruments instruments;
    private final Supplier<List<Wanted>> wanted;
    private final BooleanSupplier showing;
    private final Runnable changed;
    private final String reader = "order-window-" + READERS.incrementAndGet();
    private final Timeline clock = new Timeline(new KeyFrame(Duration.seconds(2), event -> read()));
    private Map<String, BigDecimal> prices = Map.of();
    private boolean watched;

    public OrderPrices(TodayQuotes quotes, TodayInstruments instruments, Supplier<List<Wanted>> wanted, BooleanSupplier showing, Runnable changed) {
        this.quotes = quotes;
        this.instruments = instruments;
        this.wanted = wanted;
        this.showing = showing;
        this.changed = changed;
        clock.setCycleCount(Timeline.INDEFINITE);
        clock.play();
    }

    /** Null while unknown. */
    public BigDecimal of(String order) {
        return prices.get(order);
    }

    public void read() {
        boolean now = showing.getAsBoolean();
        if (now != watched) {
            watched = now;
            quotes.watched(reader, now);
        }
        if (!now) return;
        Map<String, Listing> venues = new HashMap<>();
        for (Wanted one : wanted.get()) {
            Listing listing = one.listing();
            if (listing == null && one.instrument() != null) {
                TodayInstruments.Found found = instruments.byIds(List.of(one.instrument())).get().orElse(null);
                listing = found == null ? null : found.listing();
            }
            if (listing != null) venues.put(one.order(), listing);
        }
        Set<Listing> all = new LinkedHashSet<>(venues.values());
        Map<ListingId, com.aresstack.aitrader.domain.MarketDataSnapshot> read = quotes.want(reader, all);
        Map<String, BigDecimal> found = new HashMap<>();
        venues.forEach((order, listing) -> TodayQuotes.price(read.get(listing.id())).ifPresent(price -> found.put(order, price)));
        if (found.equals(prices)) return;
        prices = found;
        changed.run();
    }

    @Override public void close() {
        clock.stop();
        quotes.watched(reader, false);
    }
}
