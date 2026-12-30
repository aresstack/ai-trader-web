package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.Personal;
import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.watchlist.Watched;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.WatchlistEntry;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Invented rows for the tests of this package. */
final class Rows {
    static final ZonedDateTime EVENING = ZonedDateTime.of(2026, 12, 16, 18, 30, 0, 0, ZoneId.of("Europe/Berlin"));

    private Rows() {
    }

    static ListingId id(String name) {
        return new ListingId(name + ".ETR");
    }

    static WatchlistEntry entry(String name, String group) {
        return new WatchlistEntry(name, new Listing(id(name), name, "ETR", "Xetra", "EUR", null), group, "", "");
    }

    static MarketDataSnapshot price(Listing listing, String last, String before) {
        Instant now = EVENING.toInstant();
        return new MarketDataSnapshot(listing, "realtime", Optional.of(new Quote(new BigDecimal(last), null, now)), null, null,
                Optional.of(new BigDecimal(before)), null, null, null, null, now);
    }

    /** @param rank of its only hint; 0 for none */
    static WatchRow row(String name, String group, String last, String before, int rank, String hint) {
        WatchlistEntry entry = entry(name, group);
        List<WatchHint> hints = rank == 0 ? List.of() : List.of(new WatchHint(rank, WatchHint.Symbol.DATE, hint, null));
        return new WatchRow(new Watched(entry, price(entry.listing(), last, before), null, null, hints, EVENING), Map.of());
    }

    static WatchRow row(String name, String group, String last, String before) {
        return row(name, group, last, before, 0, "");
    }

    /** The same row with what its user has written down. @param wish the price he waits for; null without one */
    static WatchRow noted(WatchRow row, String note, String wish) {
        Watched value = row.value();
        WishPrice price = wish == null ? null : new WishPrice(value.key(), row.entry().instrumentName(), new BigDecimal(wish), "EUR", value.last().orElseThrow(), EVENING.toInstant());
        return new WatchRow(value.noted(new Personal(note, price, false)), Map.of());
    }
}
