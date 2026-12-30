package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/** What the alarms need from the market. Every call may block; none is made on the caller's thread of the desk. */
public interface AlertMarket {
    Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError);

    /**
     * The newest trade by another way than the quotes. Asked now and then for an open venue whose quotes stand
     * still, because the provider sometimes answers with old ones; empty when there is no other way.
     */
    default Optional<MarketDataSnapshot.Quote> newest(Listing listing) {
        return Optional.empty();
    }

    /** Candles; the answer names its period, for a range that is too long a provider takes a coarser one. */
    HistoricalDataSnapshot candles(Listing listing, HistoryRequest request);

    /** The venue the program takes for a security when none is named; empty when it has none. */
    Optional<Listing> venue(Instrument instrument);

    TradingCalendar calendar(Listing listing);

    static AlertMarket of(MarketOverview overview, ListingPreference preference) {
        return of(overview, preference, listing -> Optional.empty());
    }

    /**
     * The market the rest of the program sees.
     *
     * @param newest see {@link #newest}; may block
     */
    static AlertMarket of(MarketOverview overview, ListingPreference preference, Function<Listing, Optional<MarketDataSnapshot.Quote>> newest) {
        return new AlertMarket() {
            @Override public Optional<MarketDataSnapshot.Quote> newest(Listing listing) {
                return newest.apply(listing);
            }

            @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
                return overview.subscribeMarketData(listing, onQuote, onError);
            }

            @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
                return overview.history(listing, request);
            }

            @Override public Optional<Listing> venue(Instrument instrument) {
                return (preference == null ? ListingPreference.first() : preference).choose(instrument, overview.listings(instrument));
            }

            @Override public TradingCalendar calendar(Listing listing) {
                return VenueCalendars.of(listing.exchangeId());
            }
        };
    }
}
