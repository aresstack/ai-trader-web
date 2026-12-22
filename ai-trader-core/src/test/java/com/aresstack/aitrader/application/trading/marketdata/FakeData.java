package com.aresstack.aitrader.application.trading.marketdata;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.DataPath;
import com.aresstack.aitrader.domain.trading.data.ProductSheet;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** A data supply holding exactly the quotes, pages and rates a test puts in. */
final class FakeData implements TradingData {
    static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private final TradingData none = TradingData.unavailable(TradingMode.DEMO, "nicht im Test");
    private final Map<String, List<Listing>> listings = new HashMap<>();
    private final Map<ListingId, QuoteSnapshot> quotes = new HashMap<>();
    private final Map<String, ProductSheet> sheets = new HashMap<>();
    private final Map<String, Sourced<BigDecimal>> rates = new HashMap<>();

    static Sourced<BigDecimal> value(String number, DataQuality quality, Duration age, Duration delay) {
        return new Sourced<>(new BigDecimal(number), age == null ? null : NOW.minus(age), "Test", quality, delay, "");
    }

    static Sourced<BigDecimal> live(String number, int ageSeconds) {
        return value(number, DataQuality.LIVE, Duration.ofSeconds(ageSeconds), Duration.ZERO);
    }

    Listing quote(InstrumentRef instrument, String exchange, String currency, Sourced<BigDecimal> bid, Sourced<BigDecimal> ask,
                  Sourced<BigDecimal> last) {
        Listing listing = new Listing(new ListingId(instrument.instrumentId() + "." + exchange), instrument.instrumentId(), exchange,
                exchange, currency, BigDecimal.ONE);
        listings.computeIfAbsent(instrument.key(), key -> new ArrayList<>()).add(listing);
        quotes.put(listing.id(), new QuoteSnapshot(listing, bid, ask, last, null, null));
        return listing;
    }

    void sheet(ProductSheet sheet) {
        sheets.put(sheet.product().key(), sheet);
    }

    void rate(String base, String quote, Sourced<BigDecimal> rate) {
        rates.put(base + "/" + quote, rate);
    }

    @Override public TradingMode mode() { return TradingMode.DEMO; }
    @Override public Optional<Instrument> instrument(InstrumentRef reference) { return Optional.empty(); }
    @Override public List<Listing> listings(InstrumentRef reference) { return listings.getOrDefault(reference.key(), List.of()); }
    @Override public QuoteSnapshot quote(Listing listing) {
        return quotes.getOrDefault(listing.id(), QuoteSnapshot.unavailable(listing, "kein Kurs"));
    }
    @Override public Subscription followQuote(Listing listing, Consumer<QuoteSnapshot> onQuote, Consumer<Throwable> onError) {
        return none.followQuote(listing, onQuote, onError);
    }
    @Override public BarSeries bars(Listing listing, HistoryRequest request) { return none.bars(listing, request); }
    @Override public Subscription followBars(Listing listing, HistoryRequest request, Consumer<BarSeries> onSeries, Consumer<Throwable> onError) {
        return none.followBars(listing, request, onSeries, onError);
    }
    @Override public TradingCalendar calendar(String exchangeId) { return none.calendar(exchangeId); }
    @Override public PriceGrid priceGrid(Listing listing) { return PriceGrid.unknown(); }
    @Override public AccountState account() { return none.account(); }
    @Override public Subscription followAccount(Consumer<AccountState> onState) { return none.followAccount(onState); }
    @Override public UnderlyingLink underlying(InstrumentRef product) { return none.underlying(product); }
    @Override public Optional<ProductSheet> productSheet(InstrumentRef product) { return Optional.ofNullable(sheets.get(product.key())); }
    @Override public Sourced<BigDecimal> fxRate(String baseCurrency, String quoteCurrency) {
        return rates.getOrDefault(baseCurrency + "/" + quoteCurrency, Sourced.unavailable("Test", "kein Wechselkurs"));
    }
    @Override public OrderCostPort brokerCosts() { return none.brokerCosts(); }
    @Override public List<DataPath> paths() { return List.of(); }
    @Override public void close() { }
}
