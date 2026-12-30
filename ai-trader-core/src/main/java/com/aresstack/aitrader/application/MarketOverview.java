package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.HistoryPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.NewsPort;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.depth.MarketDepth;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

public final class MarketOverview {
    private final InstrumentSearchPort instruments;
    private final HistoryPort legacyHistory;
    private final NewsPort news;
    private final ListingPort listings;
    private final HistoricalDataPort historicalData;
    private final MarketDataPort marketData;
    private final List<Consumer<MarketDataSnapshot>> quoteListeners = new CopyOnWriteArrayList<>();

    public MarketOverview(InstrumentSearchPort instruments, HistoryPort history, NewsPort news) {
        this(instruments, history, news, null, null, null);
    }

    public MarketOverview(InstrumentSearchPort instruments, ListingPort listings,
                          HistoricalDataPort historicalData, MarketDataPort marketData,
                          NewsPort news) {
        this(instruments, null, news, listings, historicalData, marketData);
    }

    private MarketOverview(InstrumentSearchPort instruments, HistoryPort legacyHistory,
                           NewsPort news, ListingPort listings,
                           HistoricalDataPort historicalData, MarketDataPort marketData) {
        this.instruments = Objects.requireNonNull(instruments, "instruments");
        this.legacyHistory = legacyHistory;
        this.news = Objects.requireNonNull(news, "news");
        this.listings = listings;
        this.historicalData = historicalData;
        this.marketData = marketData;
    }

    public List<Instrument> search(String query) {
        return List.copyOf(instruments.search(query == null ? "" : query));
    }

    public InstrumentSearchResult findInstruments(String query) {
        return instruments.find(query == null ? "" : query);
    }

    /** Instrument details by provider id; empty when the provider does not know the id. */
    public java.util.Optional<Instrument> instrument(String instrumentId) {
        if (instrumentId == null || instrumentId.isBlank()) return java.util.Optional.empty();
        return instruments.resolve(instrumentId);
    }

    /** The name people know the instrument by; the provider's name where there is no other. */
    public String commonName(Instrument instrument) {
        return instruments.commonName(instrument).orElse(instrument.name());
    }

    /** The instrument by the name and the short sign people know it by, for display only. */
    public Instrument asKnown(Instrument instrument) {
        String symbol = instrument.symbol().isBlank() ? instruments.commonSign(instrument).orElse("") : instrument.symbol();
        return new Instrument(instrument.id(), commonName(instrument), instrument.venue(), instrument.currency(), instrument.isin(),
                instrument.wkn(), instrument.priceFactor(), instrument.exchangeIds(), symbol, instrument.type(), instrument.issuer());
    }

    /** Whether the search text leaves no doubt that this instrument is meant: its number, or the name everybody knows it by. */
    public boolean means(String text, Instrument instrument) {
        return instruments.means(text, instrument);
    }

    public List<Candle> candles(Instrument instrument) {
        if (legacyHistory == null) throw new IllegalStateException("Select a listing and history range.");
        return List.copyOf(legacyHistory.loadCandles(instrument));
    }

    public List<Listing> listings(Instrument instrument) {
        if (listings == null) throw new IllegalStateException("Listing service is unavailable.");
        return List.copyOf(listings.findListings(instrument));
    }

    public HistoricalDataSnapshot history(Listing listing, HistoryRequest request) {
        if (historicalData == null) throw new IllegalStateException("Historical data service is unavailable.");
        return historicalData.load(listing, request);
    }

    public com.aresstack.aitrader.application.port.Subscription subscribeHistory(
            Listing listing, HistoryRequest request,
            java.util.function.Consumer<HistoricalDataSnapshot> onSnapshot,
            java.util.function.Consumer<Throwable> onError) {
        if (historicalData == null) throw new IllegalStateException("Historical data service is unavailable.");
        return historicalData.subscribe(listing, request, onSnapshot, onError);
    }

    public MarketDataSnapshot marketData(Listing listing) {
        if (marketData == null) throw new IllegalStateException("Market data service is unavailable.");
        MarketDataSnapshot quote = marketData.load(listing);
        heard(quote);
        return quote;
    }

    public com.aresstack.aitrader.application.port.Subscription subscribeMarketData(
            Listing listing, java.util.function.Consumer<MarketDataSnapshot> onSnapshot,
            java.util.function.Consumer<Throwable> onError) {
        if (marketData == null) throw new IllegalStateException("Market data service is unavailable.");
        return marketData.subscribe(listing, quote -> {
            heard(quote);
            onSnapshot.accept(quote);
        }, onError);
    }

    /** Also hears every quote anybody asks for here, on the thread it arrives on; must be quick. */
    public void onQuote(Consumer<MarketDataSnapshot> listener) {
        quoteListeners.add(listener);
    }

    private void heard(MarketDataSnapshot quote) {
        for (Consumer<MarketDataSnapshot> listener : quoteListeners) {
            try {
                listener.accept(quote);
            } catch (RuntimeException failed) {
                // Whoever only listens must not keep a quote from the one who asked for it.
                System.getLogger(MarketOverview.class.getName()).log(System.Logger.Level.WARNING, "A listener failed on a quote", failed);
            }
        }
    }

    /** Normalised market depth; every subscription starts with an empty book of its own. */
    public com.aresstack.aitrader.application.port.Subscription subscribeMarketDepth(
            Listing listing, int levels, java.util.function.Consumer<MarketDepth> onDepth,
            java.util.function.Consumer<Throwable> onError) {
        if (marketData == null) throw new IllegalStateException("Market data service is unavailable.");
        return MarketDepthFeed.subscribe(marketData, listing, levels, onDepth, onError);
    }

    public List<NewsHeadline> news() {
        return List.copyOf(news.loadNews());
    }
}
