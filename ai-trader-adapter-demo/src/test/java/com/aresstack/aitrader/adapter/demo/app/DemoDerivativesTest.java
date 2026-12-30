package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.DerivativeFinderPort;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.finder.DerivativeHit;
import com.aresstack.aitrader.domain.finder.FinderKind;
import com.aresstack.aitrader.domain.finder.FinderQuery;
import com.aresstack.aitrader.domain.finder.FinderResultPage;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The invented warrants and certificates: every kind on every sort of underlying, the same on every start, with prices that fit together. */
class DemoDerivativesTest {
    private static final String UNDERLYING = "ID_NOTATION_UNDERLYING";
    /** A German share, one traded in New York, one in dollars at home, and an index. */
    private static final List<String> UNDERLYINGS = List.of("DEMOA1", "DMARVX", "DEMOU1", "DEMOIX");
    private static final List<String> CERTIFICATES = List.of("HEBEL", "DISCOUNT", "AKTIENANLEIHEN", "BANDBREITE", "OUTPERFORMANCE", "EXPRESS", "BONUS", "KAPITALSCHUTZ");

    private static DemoBroker at(String instant) {
        DemoBroker broker = DemoBroker.create(TradingEnvironment.forTest(TradingMode.DEMO, Clock.fixed(Instant.parse(instant), TradingFixtures.ZONE)));
        broker.connect();
        return broker;
    }

    private static DemoBroker usual() {
        return at(TradingFixtures.NOW.toString());
    }

    private static FinderResultPage search(DemoBroker broker, FinderKind kind, String type, Map<String, String> values) {
        return broker.derivativeFinderPort().search(new FinderQuery(kind, type, values, 1, ""));
    }

    private static List<DerivativeHit> everything(DerivativeFinderPort finder, FinderQuery query) {
        List<DerivativeHit> hits = new ArrayList<>();
        FinderResultPage page = finder.search(query);
        for (int number = 1; number <= page.pageCount(); number++) hits.addAll(finder.search(query.withPage(number)).hits());
        return hits;
    }

    private static Instrument instrument(DemoBroker broker, String key) {
        return broker.instrumentSearchPort().search(key).getFirst();
    }

    private static Listing listing(DemoBroker broker, Instrument instrument) {
        return broker.listingPort().findListings(instrument).getFirst();
    }

    private static List<Candle> days(DemoBroker broker, Instrument instrument, String from) {
        return broker.historicalDataPort().load(listing(broker, instrument), new HistoryRequest(LocalDate.parse(from), AggregationPeriod.ONE_DAY)).candles();
    }

    @Test void everyKindIsFoundOnEverySortOfUnderlying() {
        DemoBroker broker = usual();
        for (String underlying : UNDERLYINGS) {
            for (String side : List.of("CALL", "PUT", "DISCOUNT_CALL", "DISCOUNT_PUT")) {
                assertTrue(search(broker, FinderKind.WARRANTS, "", Map.of(UNDERLYING, underlying, "PRESELECTION", side)).totalHits() > 40, underlying + " " + side);
            }
            for (String type : CERTIFICATES) {
                // Nobody issues a reverse convertible that would pay back in an index.
                boolean none = type.equals("AKTIENANLEIHEN") && underlying.equals("DEMOIX");
                assertEquals(none, search(broker, FinderKind.CERTIFICATES, type, Map.of(UNDERLYING, underlying)).hits().isEmpty(), underlying + " " + type);
            }
        }
        assertFalse(search(broker, FinderKind.CERTIFICATES, "INDEX", Map.of()).hits().isEmpty());
        assertFalse(search(broker, FinderKind.CERTIFICATES, "BASKET", Map.of()).hits().isEmpty());
        // The form offers every type that has products, and no other.
        Set<String> offered = new LinkedHashSet<>();
        broker.derivativeFinderPort().form(FinderKind.CERTIFICATES, "").productTypes().forEach(option -> offered.add(option.value()));
        Set<String> expected = new LinkedHashSet<>(CERTIFICATES);
        expected.addAll(List.of("", "INDEX", "BASKET"));
        assertEquals(expected, offered);
        broker.shutdown();
    }

    @Test void theQuoteOfAProductIsTheRowThatWasFound() {
        DemoBroker broker = usual();
        for (String underlying : UNDERLYINGS) {
            for (String type : CERTIFICATES) {
                for (DerivativeHit hit : search(broker, FinderKind.CERTIFICATES, type, Map.of(UNDERLYING, underlying)).hits()) {
                    Instrument product = instrument(broker, hit.isin());
                    assertEquals(hit.wkn(), product.wkn());
                    assertTrue(Isin.valid(product.isin()), product.isin());
                    MarketDataSnapshot quote = broker.marketDataPort().load(listing(broker, product));
                    assertEquals(hit.cell("Geld"), cell(quote.bid().orElseThrow().price()), product.name());
                    assertEquals(hit.cell("Brief"), cell(quote.ask().orElseThrow().price()), product.name());
                    assertTrue(quote.bid().get().price().compareTo(quote.ask().get().price()) < 0);
                }
            }
        }
        broker.shutdown();
    }

    private static String cell(BigDecimal price) {
        return String.format(java.util.Locale.GERMANY, "%,." + price.scale() + "f", price);
    }

    @Test void aWknMeansTheSameProductOnEveryStart() {
        DemoBroker today = usual();
        DemoBroker later = at("2026-05-12T14:00:00Z");
        for (String underlying : UNDERLYINGS) {
            for (String side : List.of("CALL", "PUT")) {
                FinderQuery query = new FinderQuery(FinderKind.WARRANTS, "", Map.of(UNDERLYING, underlying, "PRESELECTION", side), 1, "");
                for (DerivativeHit hit : today.derivativeFinderPort().search(query).hits()) {
                    Instrument before = instrument(today, hit.wkn());
                    Instrument after = instrument(later, hit.wkn());
                    assertEquals(before, after);
                    assertEquals(today.tradingData().productSheet(InstrumentRef.of(before)).orElseThrow().fields(),
                            later.tradingData().productSheet(InstrumentRef.of(after)).orElseThrow().fields());
                    assertEquals(before, later.instrumentSearchPort().resolve(before.id()).orElseThrow());
                }
            }
        }
        today.shutdown();
        later.shutdown();
    }

    @Test void thePastOfAProductFollowsItsUnderlying() {
        DemoBroker broker = at("2026-12-30T17:00:00Z");
        for (String underlying : List.of("DEMOA1", "DMARVX")) {
            Instrument share = instrument(broker, underlying);
            Instrument call = broker.derivatives().example(underlying, ProductType.CLASSIC_CALL).orElseThrow();
            Instrument put = broker.derivatives().example(underlying, ProductType.CLASSIC_PUT).orElseThrow();
            List<Candle> shares = days(broker, share, "2026-11-02");
            List<Candle> calls = days(broker, call, "2026-11-02");
            List<Candle> puts = days(broker, put, "2026-11-02");
            assertEquals(shares.stream().map(Candle::time).toList(), calls.stream().map(Candle::time).toList());
            int together = 0;
            int against = 0;
            int moves = 0;
            for (int i = 1; i < shares.size(); i++) {
                double move = shares.get(i).close().doubleValue() / shares.get(i - 1).close().doubleValue() - 1;
                if (Math.abs(move) < 0.004) continue;
                moves++;
                if (Math.signum(calls.get(i).close().subtract(calls.get(i - 1).close()).doubleValue()) == Math.signum(move)) together++;
                if (Math.signum(puts.get(i).close().subtract(puts.get(i - 1).close()).doubleValue()) == -Math.signum(move)) against++;
            }
            assertTrue(moves > 5, underlying + " moves");
            assertEquals(moves, together, call.name());
            assertEquals(moves, against, put.name());
            MarketDataSnapshot quote = broker.marketDataPort().load(listing(broker, call));
            assertEquals(quote.last().orElseThrow().price(), calls.getLast().close(), "the chart ends where the quote stands");
        }
        broker.shutdown();
    }

    @Test void aProductWhoseBarrierIsReachedEndsAtThatMoment() {
        DemoBroker before = at("2026-03-02T16:00:00Z");
        DemoBroker after = at("2026-12-30T17:00:00Z");
        int ended = 0;
        int alive = 0;
        for (DerivativeHit hit : everything(before.derivativeFinderPort(), new FinderQuery(FinderKind.CERTIFICATES, "HEBEL", Map.of(UNDERLYING, "DMARVX"), 1, ""))) {
            if (hit.cell("Knock Out").isEmpty()) continue;
            Instrument product = instrument(after, hit.wkn());
            MarketDataSnapshot quote = after.marketDataPort().load(listing(after, product));
            List<Candle> days = days(after, product, "2026-03-02");
            boolean over = quote.bid().isEmpty();
            if (over) ended++;
            else alive++;
            assertEquals(over, quote.ask().isEmpty());
            if (!over || !product.name().contains("endlos")) continue;
            assertEquals(0, new BigDecimal("0.001").compareTo(quote.last().orElseThrow().price()), product.name());
            assertEquals(quote.last().get().price(), days.getLast().close(), product.name());
            assertTrue(!quote.last().get().time().isBefore(days.getLast().time()), "the last trade is the moment it ended");
            assertTrue(quote.last().get().time().isBefore(Instant.parse("2026-12-30T17:00:00Z")));
        }
        assertTrue(ended > 10, "some were knocked out: " + ended);
        assertTrue(alive > 10, "some are still alive: " + alive);
        before.shutdown();
        after.shutdown();
    }

    @Test void theCriteriaOfTheFormLimitTheHits() {
        DemoBroker broker = usual();
        DerivativeFinderPort finder = broker.derivativeFinderPort();
        List<DerivativeHit> calls = everything(finder, new FinderQuery(FinderKind.WARRANTS, "", Map.of(UNDERLYING, "DEMOA1", "PRESELECTION", "CALL",
                "STRIKE_ABS_FROM", "95", "STRIKE_ABS_TO", "105,5", "DATE_TIME_MATURITY_FROM", "Range_CHOOSE_DATE", "DATE_TIME_MATURITY_FROM_CAL", "1.6.2026",
                "DATE_TIME_MATURITY_TO", "Range_CHOOSE_DATE", "DATE_TIME_MATURITY_TO_CAL", "31.12.2026", "ID_GROUP_ISSUER", "DO"), 1, ""));
        assertFalse(calls.isEmpty());
        for (DerivativeHit hit : calls) {
            double strike = Double.parseDouble(hit.cell("Basispreis").replace(" EUR", "").replace(',', '.'));
            assertTrue(strike >= 95 && strike <= 105.5, hit.cell("Basispreis"));
            assertTrue(hit.cell("Fälligkeit").endsWith("2026"), hit.cell("Fälligkeit"));
            assertEquals("Demo Emittent", hit.cell("Emittent"));
        }
        assertEquals(calls.size(), calls.stream().map(DerivativeHit::wkn).distinct().count(), "no hit on two pages");
        for (DerivativeHit hit : search(broker, FinderKind.CERTIFICATES, "HEBEL", Map.of(UNDERLYING, "DEMOA1", "PRESELECTION", "BULL",
                "GEARING_ASK_VALUE", "5", "GEARING_ASK_COMPARATOR", "lt", "DATE_TIME_MATURITY_FROM", "Range_ENDLESS")).hits()) {
            assertTrue(Double.parseDouble(hit.cell("Hebel").replace(',', '.')) < 5);
            assertTrue(instrument(broker, hit.wkn()).name().contains("Long"));
        }
        assertEquals(0, search(broker, FinderKind.WARRANTS, "", Map.of(UNDERLYING, "UNBEKANNT")).totalHits());
        broker.shutdown();
    }

    @Test void anExampleIsNearThePriceAndRunsForHalfAYear() {
        DemoBroker broker = usual();
        LocalDate today = LocalDate.ofInstant(TradingFixtures.NOW, TradingFixtures.ZONE);
        for (ProductType type : List.of(ProductType.CLASSIC_CALL, ProductType.TURBO_LONG, ProductType.BONUS_CERTIFICATE, ProductType.FACTOR_LONG)) {
            for (String underlying : List.of("DEMO-A", "DEMO-ARVX")) {
                Instrument product = broker.derivatives().example(underlying, type).orElseThrow();
                assertEquals(product, broker.derivatives().example(underlying, type).orElseThrow());
                Map<String, String> sheet = broker.tradingData().productSheet(InstrumentRef.of(product)).orElseThrow().fields();
                String last = sheet.get("Bewertungstag");
                if (last == null) continue;
                String[] parts = last.split("\\.");
                LocalDate day = LocalDate.of(Integer.parseInt(parts[2]), Integer.parseInt(parts[1]), Integer.parseInt(parts[0]));
                assertTrue(ChronoUnit.DAYS.between(today, day) > 180, product.name());
            }
        }
        assertTrue(broker.derivatives().example("UNBEKANNT", ProductType.CLASSIC_CALL).isEmpty());
        broker.shutdown();
    }

    @Test void oneWarrantInTheDepotIsAlwaysInItsLastWeeks() {
        for (String now : List.of("2026-03-10T10:00:00Z", "2026-12-30T10:00:00Z", "2028-08-19T10:00:00Z")) {
            DemoBroker broker = at(now);
            DemoPaper paper = (DemoPaper) broker.derivatives().find("DEMO06").orElseThrow();
            assertEquals(paper.instrument(), instrument(broker, paper.instrument().isin()), "found by its ISIN too");
            long left = ChronoUnit.DAYS.between(LocalDate.parse(now.substring(0, 10)), paper.terms.valuationDate());
            assertTrue(left >= 18 && left <= 24, now + ": " + left + " days");
            assertEquals("Call", paper.sheet().get("Typ"));
            MarketDataSnapshot quote = broker.marketDataPort().load(listing(broker, paper.instrument()));
            assertTrue(quote.bid().orElseThrow().price().compareTo(new BigDecimal("0.02")) > 0, now + ": it is still worth something");
            assertTrue(broker.accountDataPort().portfolio(TradingFixtures.ACCOUNT).positions().stream()
                    .anyMatch(position -> position.instrumentId().equals(paper.instrument().id())));
        }
    }

    /** The characters of a WKN repeat after some years; the catalogue goes on nevertheless. */
    @Test void thereAreProductsInLaterYearsToo() {
        for (String year : List.of("2028", "2031", "2036")) {
            DemoBroker broker = at(year + "-02-05T17:00:00Z");
            for (String underlying : UNDERLYINGS) {
                for (String type : CERTIFICATES) {
                    if (type.equals("AKTIENANLEIHEN") && underlying.equals("DEMOIX")) continue;
                    List<DerivativeHit> hits = search(broker, FinderKind.CERTIFICATES, type, Map.of(UNDERLYING, underlying)).hits();
                    assertFalse(hits.isEmpty(), year + " " + underlying + " " + type);
                    for (DerivativeHit hit : hits) assertEquals(hit.wkn(), instrument(broker, hit.wkn()).wkn());
                }
            }
            broker.shutdown();
        }
    }
}
