package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.finder.UnderlyingReader.Reading;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UnderlyingReaderTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:30:00Z");
    private static final Instrument AMERICAN = new Instrument("DEMOUS", "Demo Inc.", "Aktie", "USD", "US0000000000", "DEMOUS", null, List.of());
    private static final Instrument GERMAN = new Instrument("DEMODE", "Demo AG", "Aktie", "EUR", "DE0000000000", "DEMODE", null, List.of());

    private final Map<Listing, QuoteSnapshot> quotes = new LinkedHashMap<>();

    @Test
    void inTheMorningTheGermanVenueKnowsTheAmericanShareBetter() {
        quote(listing("NYQ", "NYSE", "USD"), last("120", NOW.minus(Duration.ofHours(12))));
        quote(listing("GAT", "Tradegate", "EUR"), bidAsk("99.9", "100.1"));
        Reading reading = reader().read(AMERICAN, "").orElseThrow();
        // 100 EUR at 1.25 dollars each; the products write their levels in dollars.
        assertEquals("USD", reading.currency());
        assertEquals(125, reading.price().value().doubleValue(), 1e-9);
        assertEquals("Tradegate", reading.price().source());
        assertEquals(new BigDecimal("99.9"), reading.bidEuro());
        assertEquals(new BigDecimal("100.1"), reading.askEuro());
    }

    @Test
    void whileBothTradeTheHomeExchangeCountsAndTheEuroPriceIsKept() {
        quote(listing("GAT", "Tradegate", "EUR"), bidAsk("99.9", "100.1"));
        quote(listing("NYQ", "NYSE", "USD"), bidAsk("125.4", "125.6"));
        Reading reading = reader().read(AMERICAN, "").orElseThrow();
        assertEquals(125.5, reading.price().value().doubleValue(), 1e-9);
        assertEquals("NYSE", reading.price().source());
        assertEquals(new BigDecimal("100.1"), reading.askEuro());
    }

    @Test
    void productsMayBeWrittenInAnotherCurrencyThanTheHomeExchange() {
        quote(listing("XET", "Xetra", "EUR"), bidAsk("99.9", "100.1"));
        assertEquals("EUR", reader().read(GERMAN, "").orElseThrow().currency());
        Reading dollars = reader().read(GERMAN, "USD").orElseThrow();
        assertEquals("USD", dollars.currency());
        assertEquals(125, dollars.price().value().doubleValue(), 1e-9);
    }

    @Test
    void withoutAnyPriceThereIsNoReading() {
        assertTrue(reader().read(GERMAN, "").isEmpty());
        Listing closed = listing("XET", "Xetra", "EUR");
        quotes.put(closed, QuoteSnapshot.unavailable(closed, "geschlossen"));
        assertTrue(reader().read(GERMAN, "").isEmpty());
        assertTrue(reader().fluctuation(GERMAN).isEmpty());
    }

    @Test
    void amountsAreConvertedOrMissingButNeverGuessed() {
        UnderlyingReader reader = reader();
        assertEquals(125, reader.convert(new BigDecimal("100"), "EUR", "USD").doubleValue(), 1e-9);
        assertEquals(80, reader.convert(new BigDecimal("100"), "USD", "EUR").doubleValue(), 1e-9);
        assertNull(reader.convert(new BigDecimal("100"), "EUR", "CHF"));
        assertEquals(new BigDecimal("100"), reader.convert(new BigDecimal("100"), "CHF", "CHF"));
        assertTrue(reader.awaitRate("USD", Duration.ZERO) && reader.awaitRate("EUR", Duration.ZERO));
        assertFalse(reader.awaitRate("CHF", Duration.ZERO));
        assertFalse(reader.missingRate("CHF").isBlank());
    }

    @Test
    void theFluctuationIsThatOfADailyChangeOverAYear() {
        List<Candle> days = new ArrayList<>();
        double price = 100;
        for (int i = 0; i < 40; i++) {
            days.add(candle(i, price));
            price *= i % 2 == 0 ? 1.02 : 1 / 1.02;
        }
        // Two percent a day are 31 % a year.
        assertEquals(0.314, UnderlyingReader.fluctuation(days).orElseThrow(), 0.002);
        days.add(candle(40, price / 10));
        assertEquals(0.314, UnderlyingReader.fluctuation(days).orElseThrow(), 0.002, "a split is no fluctuation");
        assertTrue(UnderlyingReader.fluctuation(days.subList(0, 10)).isEmpty());
    }

    private static Candle candle(int day, double close) {
        BigDecimal price = BigDecimal.valueOf(close);
        return new Candle(NOW.minus(Duration.ofDays(60 - day)), price, price, price, price, BigDecimal.ONE);
    }

    private UnderlyingReader reader() {
        TradingData nothing = TradingData.unavailable(TradingMode.DEMO, "Test");
        // Only what the reader asks for; everything else stays unavailable.
        TradingData data = (TradingData) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {TradingData.class}, (proxy, method, arguments) -> switch (method.getName()) {
            case "listings" -> List.copyOf(quotes.keySet());
            case "quote" -> quotes.get((Listing) arguments[0]);
            case "fxRate" -> arguments[1].equals("USD") ? Sourced.of(new BigDecimal("1.25"), NOW, "Test", DataQuality.LIVE) : Sourced.unavailable("Test", "unbekannt");
            default -> method.invoke(nothing, arguments);
        });
        return new UnderlyingReader(data, CurrencyRates::none, ListingPreference.first(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static Listing listing(String exchange, String venue, String currency) {
        return new Listing(new ListingId(exchange), "DEMO", exchange, venue, currency, null);
    }

    private void quote(Listing listing, Function<Listing, QuoteSnapshot> quote) {
        quotes.put(listing, quote.apply(listing));
    }

    private static Function<Listing, QuoteSnapshot> bidAsk(String bid, String ask) {
        return listing -> new QuoteSnapshot(listing, value(bid, NOW), value(ask, NOW), null, null, null);
    }

    private static Function<Listing, QuoteSnapshot> last(String price, Instant at) {
        return listing -> new QuoteSnapshot(listing, null, null, value(price, at), null, null);
    }

    private static Sourced<BigDecimal> value(String price, Instant at) {
        return Sourced.of(new BigDecimal(price), at, "Test", DataQuality.LIVE);
    }
}
