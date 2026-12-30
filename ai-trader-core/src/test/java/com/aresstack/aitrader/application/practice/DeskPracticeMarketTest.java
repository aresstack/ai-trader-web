package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.derivative.DividendSource;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.DividendOutlook;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.practice.ScriptedMarket.MORNING;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.SHARE;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.XETRA;
import static com.aresstack.aitrader.application.practice.ScriptedMarket.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the practice account asks the real data supply for, and what it never takes from it. */
class DeskPracticeMarketTest {
    private static final Listing FRANKFURT = venue("DEMO-U@FSE", "EUR"), NASDAQ = venue("DEMO-U@NASDAQ", "USD"), POINTS = venue("DEMO-I@IX", "PKT");
    private static final Instrument TURBO = new Instrument("DEMO-T", "Demo-Turbo", "", "EUR", "", "DEMO01", null, List.of(), "", "Knock-out"),
            UNDERLYING = new Instrument("DEMO-U", "Demo US", "", "USD", "US000DEMO0U1", "", null, List.of(), "", "Aktie"),
            INDEX = new Instrument("DEMO-I", "Demo Index", "", "PKT", "", "", null, List.of(), "", "Index");

    private final List<HistoryRequest> asked = new ArrayList<>();
    private final Map<String, Sourced<BigDecimal>> rates = new HashMap<>();
    private DataQuality history = DataQuality.LIVE;
    private ProductLink link = ProductLink.searching(TURBO);
    private DividendSource dividends = DividendSource.none("Test");

    /** Answers only what the practice account may ask; anything else, above all the account and the broker's costs, fails the test. */
    private final TradingData data = proxy(TradingData.class, (self, method, arguments) -> switch (method.getName()) {
        case "bars" -> bars((Listing) arguments[0], (HistoryRequest) arguments[1]);
        case "calendar" -> TradingCalendar.weekdays(ScriptedMarket.BERLIN, java.time.LocalTime.of(9, 0), java.time.LocalTime.of(17, 30), null);
        case "fxRate" -> rates.getOrDefault(arguments[0] + "/" + arguments[1], Sourced.unavailable("Test", "kein Kurs"));
        default -> throw new AssertionError("The practice account must not ask for " + method.getName());
    });

    private DeskPracticeMarket market() {
        return new DeskPracticeMarket(data, proxy(CostPlanning.class, (self, method, arguments) -> {
            throw new AssertionError(method.getName());
        }), DerivativeAnalysis.unavailable("Test"), () -> proxy(ProductLinks.class, (self, method, arguments) -> link),
                proxy(CurrencyRates.class, (self, method, arguments) -> past((String) arguments[1], (LocalDate) arguments[2])), dividends, new ScriptedMarket(), null);
    }

    /** A dollar rate for one day only. */
    private static Optional<ExchangeRate> past(String currency, LocalDate day) {
        return currency.equals("USD") && day.equals(LocalDate.of(2026, 2, 27)) ? Optional.of(new ExchangeRate("EUR", "USD", d("1.20"),
                ExchangeRate.Kind.REFERENCE, day, MORNING, "Test", DataQuality.DELAYED)) : Optional.empty();
    }

    @Test void whatWasMissedIsReadInTheFinestCandlesTheProviderKeeps() {
        assertEquals(AggregationPeriod.ONE_MINUTE, finest(Duration.ofMinutes(20)));
        assertEquals(AggregationPeriod.FIVE_MINUTES, finest(Duration.ofHours(20)), "since yesterday");
        assertEquals(AggregationPeriod.FIFTEEN_MINUTES, finest(Duration.ofDays(4)));
        assertEquals(AggregationPeriod.ONE_HOUR, finest(Duration.ofDays(9)));
        assertEquals(AggregationPeriod.ONE_DAY, finest(Duration.ofDays(40)));
        // From the very moment on, not from the beginning of the day: a price from before the order must not count.
        assertEquals(MORNING.minus(Duration.ofMinutes(20)), asked.getFirst().start());
        assertEquals(LocalDate.of(2026, 1, 21), asked.getLast().startDate());
    }

    private AggregationPeriod finest(Duration ago) {
        PracticeMarket.Candles candles = market().candles(XETRA, MORNING.minus(ago), MORNING).orElseThrow();
        AggregationPeriod period = asked.getLast().period();
        assertEquals(BarSeries.nominal(period), candles.length());
        assertEquals(1, candles.candles().size(), "the candle still running says nothing yet");
        return period;
    }

    @Test void withoutAHistoryNothingIsCaughtUpInsteadOfMissingATrade() {
        history = DataQuality.UNAVAILABLE;
        assertTrue(market().candles(XETRA, MORNING.minusSeconds(600), MORNING).isEmpty());
        assertTrue(market().days(XETRA, LocalDate.of(2026, 2, 2)).isEmpty());
    }

    @Test void euroNeedNoRateAndAnUnknownRateStaysUnknown() {
        assertEquals(Optional.of(BigDecimal.ONE), market().perEuro("eur"));
        assertTrue(market().perEuro("USD").isEmpty());
        rates.put("EUR/USD", Sourced.of(d("1.25"), MORNING, "Test", DataQuality.LIVE));
        assertEquals(Optional.of(d("1.25")), market().perEuro("USD"));
        rates.put("EUR/USD", Sourced.of(BigDecimal.ZERO, MORNING, "Test", DataQuality.LIVE));
        assertTrue(market().perEuro("USD").isEmpty());
    }

    @Test void whatIsBookedAfterwardsNeedsTheRateOfThatDay() {
        assertEquals(Optional.of(d("1.20")), market().perEuro("USD", LocalDate.of(2026, 2, 27)));
        assertTrue(market().perEuro("USD", LocalDate.of(2026, 2, 26)).isEmpty());
    }

    @Test void aBarrierIsWatchedWithAPriceInItsOwnCurrency() {
        assertTrue(market().product(TURBO).isEmpty(), "nothing is known yet");
        link = link.withTerms(terms("USD"), Optional.empty(), MORNING);
        assertEquals(Optional.empty(), market().product(TURBO).orElseThrow().underlying(), "terms alone do not say where to look");
        link = link.to(UNDERLYING, Optional.of(FRANKFURT));
        assertEquals(Optional.empty(), market().product(TURBO).orElseThrow().underlying(), "euros say nothing about a barrier in dollars");
        link = link.to(UNDERLYING, Optional.of(NASDAQ));
        assertEquals(new PracticeMarket.Product(terms("USD"), Optional.of(NASDAQ)), market().product(TURBO).orElseThrow());
        // A barrier in pounds is no price in pence.
        link = link.withTerms(terms("GBP"), Optional.empty(), MORNING).to(UNDERLYING, Optional.of(venue("DEMO-U@LON", "GBp")));
        assertEquals(Optional.empty(), market().product(TURBO).orElseThrow().underlying());
        link = link.to(UNDERLYING, Optional.of(venue("DEMO-U@LON", "GBP")));
        assertTrue(market().product(TURBO).orElseThrow().underlying().isPresent());
        // An index is quoted in points, whatever currency its products are written in.
        link = link.withTerms(terms("EUR"), Optional.empty(), MORNING).to(INDEX, Optional.of(POINTS));
        assertEquals(Optional.of(POINTS), market().product(TURBO).orElseThrow().underlying());
    }

    @Test void aShareIsNoProduct() {
        link = ProductLink.itself(SHARE);
        assertTrue(market().product(SHARE).isEmpty());
    }

    @Test void onlyAnAnnouncedDividendBecomesMoney() {
        LocalDate day = LocalDate.of(2026, 3, 2);
        dividends = (underlying, currency, after, until, knownAt) -> currency.equals("USD") ? new DividendOutlook(List.of(
                new DividendOutlook.Payment(day, d("0.50"), false), new DividendOutlook.Payment(day, d("0.55"), true)), null, "Test", DataQuality.LIVE, "")
                : DividendOutlook.unknown("nicht in " + currency);
        assertEquals(List.of(new PracticeMarket.Dividend(day, d("0.50"), "USD")), market().dividends(SHARE, "EUR", day.minusDays(1), day),
                "in the currency the company states it, the guess left out");
        Instrument nameless = new Instrument("DEMO-X", "Demo ohne ISIN", "", "EUR", "", "", null, List.of());
        assertTrue(market().dividends(nameless, "EUR", day.minusDays(1), day).isEmpty());
    }

    @Test void theTariffKnowsSharesFundsAndProductsApart() {
        assertEquals("SHARE", market().feeGroup(SHARE));
        assertEquals("ETF", market().feeGroup(of("Fonds")));
        assertEquals("WARRANT", market().feeGroup(of("Optionsschein")));
        assertEquals("CERTIFICATE", market().feeGroup(of("Discount-Zertifikat")));
        assertEquals("", market().feeGroup(of("")));
    }

    // ── The supply ──────────────────────────────────────────────

    private BarSeries bars(Listing listing, HistoryRequest request) {
        asked.add(request);
        Instant start = request.startInstant(ScriptedMarket.BERLIN);
        return new BarSeries(listing, request.period(), ScriptedMarket.BERLIN, history == DataQuality.UNAVAILABLE ? List.of()
                : List.of(Bar.closed(candle(start)), new Bar(candle(start.plus(BarSeries.nominal(request.period()))), false, 0)), "Test", history, MORNING, false);
    }

    private static Candle candle(Instant time) {
        return new Candle(time, d("100"), d("101"), d("99"), d("100"), 10);
    }

    private static DerivativeTerms terms(String currency) {
        return new DerivativeTerms(InstrumentRef.of(TURBO), ProductType.TURBO_LONG, Optional.empty(), currency, "EUR", d("80"), null, d("80"), d("0.1"), null, null, null, false, false, "",
                Set.of(), "Test", MORNING);
    }

    private static Instrument of(String type) {
        return new Instrument("DEMO-" + type, "Demo", "", "EUR", "", "", null, List.of(), "", type);
    }

    private static Listing venue(String id, String currency) {
        String[] parts = id.split("@");
        return new Listing(new ListingId(id), parts[0], parts[1], parts[1], currency, BigDecimal.ONE);
    }

    private static <T> T proxy(Class<T> type, InvocationHandler answers) {
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, (self, method, arguments) -> {
            if (method.getDeclaringClass() == Object.class) return method.getName().equals("hashCode") ? 0 : method.getName().equals("equals") ? self == arguments[0] : type.getSimpleName();
            try {
                return answers.invoke(self, method, arguments);
            } catch (InvocationTargetException failure) {
                throw failure.getCause();
            }
        }));
    }
}
