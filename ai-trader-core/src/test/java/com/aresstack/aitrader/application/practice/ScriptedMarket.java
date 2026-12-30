package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

/** A market a test moves by hand: clock, quotes, candles, rates and products. */
final class ScriptedMarket extends Clock implements PracticeMarket {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Monday, half past ten in Frankfurt. */
    static final Instant MORNING = Instant.parse("2026-03-02T09:30:00Z");
    static final Instrument SHARE = new Instrument("DEMO-A", "Demo Aktie", "", "EUR", "DE000DEMO0A1", "DEMO0A", BigDecimal.ONE,
            List.of("XETRA"), "", "Aktie");
    static final Listing XETRA = new Listing(new ListingId("DEMO-A@XETRA"), "DEMO-A", "XETRA", "Xetra", "EUR", BigDecimal.ONE);
    static final Listing NEW_YORK = new Listing(new ListingId("DEMO-A@NYSE"), "DEMO-A", "NYSE", "New York", "USD", BigDecimal.ONE);

    Instant now = MORNING;
    final Map<String, Instrument> instruments = new HashMap<>(Map.of("DEMO-A", SHARE));
    final Map<String, QuoteSnapshot> quotes = new HashMap<>();
    final Map<String, Consumer<QuoteSnapshot>> streams = new HashMap<>();
    final Map<String, List<Candle>> minutes = new HashMap<>();
    final Map<String, List<Candle>> days = new HashMap<>();
    final Map<String, BigDecimal> rates = new HashMap<>();
    final Map<String, BigDecimal> pastRates = new HashMap<>();
    final Map<String, DerivativeTerms> terms = new HashMap<>();
    final Map<String, List<Dividend>> dividends = new HashMap<>();
    Listing underlying;
    Money tariff;
    /** The order size from which on there is no fee; null when every order costs one. */
    BigDecimal freeFrom;
    boolean historyDown;
    int historyRequests;
    /** Listings whose closing prices were asked for, in this order. */
    final List<String> closesAsked = new ArrayList<>();

    static BigDecimal d(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    // ── Script ──────────────────────────────────────────────────

    void quote(Listing listing, String bid, String ask) {
        quote(listing, bid, ask, DataQuality.LIVE, now, null);
    }

    void quote(Listing listing, String bid, String ask, DataQuality quality, Instant asOf, String size) {
        Sourced<BigDecimal> pieces = size == null ? null : Sourced.of(d(size), asOf, "Test", quality);
        QuoteSnapshot snapshot = new QuoteSnapshot(listing, bid == null ? null : Sourced.of(d(bid), asOf, "Test", quality),
                ask == null ? null : Sourced.of(d(ask), asOf, "Test", quality), bid == null ? null : Sourced.of(d(bid), asOf, "Test", quality), pieces, pieces);
        publish(listing, snapshot);
    }

    void trade(Listing listing, String last, Instant asOf) {
        publish(listing, new QuoteSnapshot(listing, null, null, Sourced.of(d(last), asOf, "Test", DataQuality.LIVE), null, null));
    }

    private void publish(Listing listing, QuoteSnapshot snapshot) {
        quotes.put(listing.id().value(), snapshot);
        Consumer<QuoteSnapshot> reader = streams.get(listing.id().value());
        if (reader != null) reader.accept(snapshot);
    }

    void stale(Listing listing) {
        QuoteSnapshot old = quotes.get(listing.id().value());
        publish(listing, new QuoteSnapshot(listing, old.bid().withQuality(DataQuality.STALE), old.ask().withQuality(DataQuality.STALE),
                old.last().withQuality(DataQuality.STALE), null, null));
    }

    void minute(Listing listing, String time, String open, String high, String low, String close) {
        minutes.computeIfAbsent(listing.id().value(), key -> new ArrayList<>())
                .add(new Candle(Instant.parse(time), d(open), d(high), d(low), d(close), 100));
    }

    void pass(Duration time) {
        now = now.plus(time);
    }

    // ── Clock ───────────────────────────────────────────────────

    @Override public ZoneId getZone() { return BERLIN; }
    @Override public Clock withZone(ZoneId zone) { return this; }
    @Override public Instant instant() { return now; }

    // ── Market ──────────────────────────────────────────────────

    @Override public Optional<Instrument> instrument(String instrumentId) {
        return Optional.ofNullable(instruments.get(instrumentId));
    }

    @Override public QuoteSnapshot quote(Listing listing) {
        return quotes.getOrDefault(listing.id().value(), QuoteSnapshot.unavailable(listing, "Kein Kurs."));
    }

    @Override public Subscription follow(Listing listing, Consumer<QuoteSnapshot> onQuote) {
        streams.put(listing.id().value(), onQuote);
        if (quotes.containsKey(listing.id().value())) onQuote.accept(quotes.get(listing.id().value()));
        return () -> streams.remove(listing.id().value());
    }

    @Override public Optional<Candles> candles(Listing listing, Instant since, Instant now) {
        historyRequests++;
        if (historyDown) return Optional.empty();
        return Optional.of(new Candles(Duration.ofMinutes(1), minutes.getOrDefault(listing.id().value(), List.of()).stream()
                .filter(candle -> !candle.time().isBefore(since) && candle.time().isBefore(now)).toList()));
    }

    @Override public Optional<List<Candle>> days(Listing listing, LocalDate from) {
        closesAsked.add(listing.id().value());
        return historyDown ? Optional.empty() : Optional.of(days.getOrDefault(listing.id().value(), List.of()));
    }

    @Override public TradingCalendar calendar(String exchangeId) {
        return TradingCalendar.weekdays(BERLIN, LocalTime.of(9, 0), LocalTime.of(17, 30), null);
    }

    @Override public Optional<BigDecimal> perEuro(String currency) {
        return Optional.ofNullable(rates.get(currency));
    }

    @Override public Optional<BigDecimal> perEuro(String currency, LocalDate day) {
        return Optional.ofNullable(pastRates.get(currency + day));
    }

    @Override public FeeQuote fee(FeeRequest request) {
        if (tariff == null) return FeeQuote.unknown("", "Kein Tarif.");
        boolean free = freeFrom != null && request.volume().amount().compareTo(freeFrom) >= 0;
        return FeeQuote.estimated(free ? Money.zero(tariff.currency()) : tariff, "test", "test");
    }

    @Override public String feeGroup(Instrument instrument) {
        return com.aresstack.aitrader.domain.trading.derivative.ProductType.tariffGroupOf(instrument.type());
    }

    @Override public Optional<Product> product(Instrument instrument) {
        return Optional.ofNullable(terms.get(instrument.id())).map(known -> new Product(known, Optional.ofNullable(underlying)));
    }

    @Override public Optional<BigDecimal> payout(DerivativeTerms product, BigDecimal underlyingPrice, LocalDate day) {
        return Optional.of(underlyingPrice.subtract(product.strike()).max(BigDecimal.ZERO).multiply(product.ratio()));
    }

    @Override public List<Dividend> dividends(Instrument instrument, String currency, LocalDate after, LocalDate until) {
        return dividends.getOrDefault(instrument.id(), List.of()).stream()
                .filter(paid -> paid.exDay().isAfter(after) && !paid.exDay().isAfter(until)).toList();
    }
}
