package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.company.SecurityLookup;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.tools.DeskToolResult;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuoteToolsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday, 16:30 in Berlin. */
    private static final Instant NOW = Instant.parse("2026-03-04T15:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);
    private static final Instrument CAR = instrument("DE0000000085", "DEMO85", "Demo Auto AG", "Aktie", "EUR");
    private static final Instrument CHIP = instrument("US0000000010", "DEMO10", "Demo Chip Corp", "Aktie", "USD");
    private static final Instrument DEMO_INDEX = instrument("DE0000000093", "DEMO93", "Demo Index", "Index", "PKT");
    private static final Instrument WARRANT = instrument("DE000DEMO018", "DEMO01", "Call Demo Chip 140 12/26", "Optionsschein", "EUR");

    private final Map<String, Instrument> instruments = new HashMap<>();
    private final Map<String, List<Listing>> listings = new HashMap<>();
    private final Map<String, MarketDataSnapshot> prices = new HashMap<>();
    private final Map<String, DailySeries> kept = new HashMap<>();
    private final Map<String, ProductLink> products = new HashMap<>();
    private RuntimeException offline;
    private CountDownLatch slow;

    @Test
    void aShareComesWithPriceVenueTimeAndItsPast() {
        listed(CAR, "ETR", "Xetra", "EUR");
        priced(CAR, "ETR", "52.00", "50.00", "51.98", "52.02");
        kept.put(CAR.isin(), series(CAR, 40, 0.1));
        String text = quote("DEMO85");
        assertTrue(text.startsWith("Demo Auto AG (WKN DEMO85, ISIN DE0000000085)"), text);
        assertTrue(text.contains("Xetra: 52,00 €, +4 % zum Vortag (50,00), 16:29, Echtzeit"), text);
        assertTrue(text.contains("Geld 51,98, Brief 52,02, Spanne 0,08 %"), text);
        assertTrue(text.contains("Tag 49,50 bis 52,50; 1.234.567 Stück gehandelt"), text);
        assertTrue(text.contains("Entwicklung bis zum Schluss am Di. 03.03.: 1 Woche +"), text);
        assertTrue(text.contains("1 Monat +"), text);
        assertFalse(text.contains("3 Monate"), "Prices of forty days say nothing about three months: " + text);
        assertTrue(text.contains("Spanne seit"), text);
        assertTrue(text.contains("üblich am Tag ±"), text);
    }

    @Test
    void anAmericanShareIsQuotedAtHomeAndWhereTheUserTrades() {
        listed(CHIP, "NYSE", "NYSE", "USD");
        listed(CHIP, "FRA", "Frankfurt", "EUR");
        priced(CHIP, "NYSE", "130.00", "128.00", "129.95", "130.05");
        priced(CHIP, "FRA", "120.00", "118.00", "119.90", "120.10");
        String text = quote("DEMO10");
        assertTrue(text.indexOf("NYSE: 130,00 $") > 0 && text.indexOf("NYSE: 130,00 $") < text.indexOf("Frankfurt: 120,00 €"), text);
    }

    @Test
    void afterHoursAPriceOfZeroIsNoPrice() {
        listed(CAR, "ETR", "Xetra", "EUR");
        priced(CAR, "ETR", "52.00", "50.00", "0", "52.02");
        String text = quote("Demo Auto AG");
        assertTrue(text.contains("52,00 €"), text);
        assertFalse(text.contains("Spanne 100") || text.contains("Geld"), text);
    }

    @Test
    void aWarrantComesWithWhatIsBehindIt() {
        listed(CHIP, "NYSE", "NYSE", "USD");
        priced(CHIP, "NYSE", "130.00", "128.00", "129.95", "130.05");
        listed(WARRANT, "STU", "Stuttgart", "EUR");
        priced(WARRANT, "STU", "1.20", "1.00", "1.19", "1.21");
        DerivativeTerms terms = new DerivativeTerms(InstrumentRef.of(WARRANT), ProductType.CLASSIC_CALL, Optional.empty(), "USD", "EUR", new BigDecimal("140"), null, null,
                new BigDecimal("0.1"), LocalDate.of(2026, 12, 18), LocalDate.of(2026, 12, 18), null, false, false, "Demo Bank", Set.of(), "Demo", NOW);
        products.put(WARRANT.id(), new ProductLink(WARRANT, ProductLink.State.KNOWN, Optional.of(CHIP), Optional.empty(), List.of(),
                Optional.of(terms), Optional.empty(), false, Optional.of(NOW)));
        String text = quote("DEMO01");
        assertTrue(text.contains("Stuttgart: 1,20 €, +20 % zum Vortag"), text);
        assertTrue(text.contains("Optionsschein (Call) auf Demo Chip Corp") || text.contains("auf Demo Chip Corp, gewinnt, wenn der Kurs steigt"), text);
        assertTrue(text.contains("Aus dem Geld: Der Kurs muss noch 7,7 % laufen"), text);
        assertTrue(text.contains("Dahinter: Demo Chip Corp (WKN DEMO10"), text);
        assertTrue(text.contains("NYSE: 130,00 $"), text);

        // And the share names the warrants on it.
        assertTrue(quote("DEMO10").contains("im Programm schon vorkamen: Call Demo Chip 140 12/26 (WKN DEMO01"), quote("DEMO10"));
    }

    @Test
    void severalAreAskedAtOnceAndASlowOneHoldsNobodyUp() {
        listed(CAR, "ETR", "Xetra", "EUR");
        priced(CAR, "ETR", "52.00", "50.00", "51.98", "52.02");
        listed(CHIP, "NYSE", "NYSE", "USD");
        slow = new CountDownLatch(1);
        try {
            String text = tools().waiting(Duration.ofMillis(400)).quotes(List.of("DEMO10", "DEMO85", "Inc."));
            assertTrue(text.startsWith("DEMO10: Der Kurs kam nicht rechtzeitig."), text);
            assertTrue(text.contains("Xetra: 52,00 €"), text);
            assertEquals(2, text.split("\n\n").length, "\"Inc.\" is no name of its own: " + text);
        } finally {
            slow.countDown();
        }
    }

    @Test
    void aNameThatFitsSeveralIsNotGuessed() {
        for (String name : List.of("Beispiel Bank AG", "Beispiel Bau AG")) {
            Instrument one = instrument("DE00000000" + name.length() + "0", "DEMO" + name.length(), name, "Aktie", "EUR");
            instruments.put(one.id(), one);
        }
        String text = quote("Beispiel");
        assertTrue(text.startsWith("„Beispiel“: Das können mehrere sein: "), text);
        assertTrue(text.contains("Beispiel Bank AG (WKN DEMO16") && text.contains("Beispiel Bau AG") && text.endsWith("Nenn die WKN oder ISIN."), text);
        // One of them is on the user's own list, so it is meant; the others are still named.
        assertTrue(quote("Demo").startsWith("Demo Auto AG (WKN DEMO85, ISIN DE0000000085) · auch möglich: "), quote("Demo"));
        assertEquals("„Nirgendwo“: Dazu finde ich kein Wertpapier.", quote("Nirgendwo"));
    }

    @Test
    void anIndexIsMeantByItsName() {
        listed(DEMO_INDEX, "IX", "Index", "PKT");
        priced(DEMO_INDEX, "IX", "25000", "24900", "0", "0");
        assertTrue(quote("demo index").contains("Index: 25.000,00 Punkte, +0,4 % zum Vortag"), quote("demo index"));
    }

    @Test
    void withoutAConnectionTheLastKeptCloseIsNamedWithItsDay() {
        kept.put(CAR.isin(), series(CAR, 40, 0.1));
        offline = new IllegalStateException("Nicht angemeldet.");
        String text = quote("Demo Auto");
        assertTrue(text.startsWith("Demo Auto AG (WKN DEMO85, ISIN DE0000000085)"), text);
        assertTrue(text.contains("Kein laufender Kurs: Nicht angemeldet."), text);
        assertTrue(text.contains("Letzter gespeicherter Schlusskurs: 53,90 € am 03.03.26"), text);
    }

    @Test
    void currenciesAreKnownByTheirPair() {
        String text = quote("EUR/USD");
        assertTrue(text.startsWith("EUR/USD: "), text);
        assertTrue(quote("Dollarkurs").startsWith("EUR/USD: "), quote("Dollarkurs"));
        assertTrue(quote("ABC-DEF").startsWith("„ABC-DEF“"), "No such currencies, so it is a security");
    }

    @Test
    void theToolSaysWhatIsMissing() throws Exception {
        DeskToolbox toolbox = new DeskToolbox();
        tools().register(toolbox);
        String answer = ((DeskToolResult.Text) toolbox.find("market_quote").orElseThrow().handler().call(Map.of("securities", " , "))).text();
        assertTrue(answer.startsWith("Nenn mindestens ein Wertpapier"), answer);
    }

    // ── A small market ─────────────────────────────────────────

    private String quote(String name) {
        return tools().quotes(List.of(name));
    }

    private QuoteTools tools() {
        instruments.putIfAbsent(CAR.id(), CAR);
        instruments.putIfAbsent(CHIP.id(), CHIP);
        instruments.putIfAbsent(DEMO_INDEX.id(), DEMO_INDEX);
        instruments.putIfAbsent(WARRANT.id(), WARRANT);
        InstrumentSearchPort search = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) {
                if (offline != null) throw offline;
                String asked = query.toLowerCase(java.util.Locale.ROOT);
                return instruments.values().stream().filter(instrument -> instrument.isin().equalsIgnoreCase(query) || instrument.wkn().equalsIgnoreCase(query)
                        || instrument.name().toLowerCase(java.util.Locale.ROOT).startsWith(asked)).toList();
            }
        };
        MarketOverview market = new MarketOverview(search, instrument -> {
            if (offline != null) throw offline;
            return listings.getOrDefault(instrument.id(), List.of());
        }, new com.aresstack.aitrader.application.port.HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing listing, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override public Subscription subscribe(Listing listing, HistoryRequest request, java.util.function.Consumer<HistoricalDataSnapshot> onSnapshot,
                                                    java.util.function.Consumer<Throwable> onError) {
                throw new UnsupportedOperationException();
            }
        }, new com.aresstack.aitrader.application.port.MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) {
                MarketDataSnapshot price = prices.get(listing.id().value());
                if (price == null && slow != null) {
                    try {
                        slow.await(20, TimeUnit.SECONDS);
                    } catch (InterruptedException stopped) {
                        Thread.currentThread().interrupt();
                    }
                }
                if (price == null) throw new IllegalStateException("Kein Kurs.");
                return price;
            }

            @Override public Subscription subscribe(Listing listing, java.util.function.Consumer<MarketDataSnapshot> onSnapshot,
                                                    java.util.function.Consumer<Throwable> onError) {
                throw new UnsupportedOperationException();
            }
        }, List::of);
        SecurityLookup lookup = new SecurityLookup(List.of(() -> List.of(new SecurityLookup.Security(CAR.isin(), CAR.wkn(), "", CAR.name()))), null);
        DailyHistory history = new DailyHistory() {
            @Override public Optional<DailySeries> series(String isin, String name, HomeMarket home, int sessions) {
                return stored(isin, home);
            }

            @Override public Optional<DailySeries> stored(String isin, HomeMarket home) {
                return Optional.ofNullable(kept.get(isin));
            }
        };
        ProductLinks links = new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) {
                return products.getOrDefault(instrument.id(), ProductLink.itself(instrument));
            }

            @Override public List<ProductLink> on(Instrument underlying) {
                return products.values().stream().filter(link -> link.underlying().map(Instrument::id).filter(underlying.id()::equals).isPresent()).toList();
            }

            @Override public Subscription onChange(java.util.function.Consumer<ProductLink> listener) {
                return () -> { };
            }

            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
            }

            @Override public void choose(Instrument product, Instrument underlying) {
            }
        };
        ListingPreference frankfurt = ListingPreference.exchange("FRA");
        return new QuoteTools(new NamedSecurities(market, lookup), market, frankfurt, () -> Optional.of(history), () -> links, CurrencyRates::none,
                Executors.newVirtualThreadPerTaskExecutor(), Clock.fixed(NOW, BERLIN), BERLIN);
    }

    private static Instrument instrument(String isin, String wkn, String name, String type, String currency) {
        return new Instrument(isin, name, "", currency, isin, wkn, BigDecimal.ONE, List.of(), "", type, "");
    }

    private void listed(Instrument instrument, String exchange, String venue, String currency) {
        listings.computeIfAbsent(instrument.id(), id -> new ArrayList<>())
                .add(new Listing(new ListingId(instrument.id() + "@" + exchange), instrument.id(), exchange, venue, currency, BigDecimal.ONE));
    }

    private void priced(Instrument instrument, String exchange, String last, String before, String bid, String ask) {
        Listing listing = listings.get(instrument.id()).stream().filter(one -> one.exchangeId().equals(exchange)).findFirst().orElseThrow();
        Instant time = NOW.minusSeconds(60);
        prices.put(listing.id().value(), new MarketDataSnapshot(listing, "realtime", at(last, time), at(bid, time), at(ask, time),
                Optional.of(new BigDecimal(before)), Optional.empty(), Optional.of(new BigDecimal("52.50")), Optional.of(new BigDecimal("49.50")),
                Optional.of(new BigDecimal("1234567")), NOW));
    }

    private static Optional<MarketDataSnapshot.Quote> at(String price, Instant time) {
        return Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, time));
    }

    /** Closes that rise by a step each day up to yesterday. */
    private static DailySeries series(Instrument instrument, int sessions, double step) {
        List<DailyBar> bars = new ArrayList<>();
        LocalDate day = TODAY.minusDays(1);
        for (int back = 0; back < sessions; day = day.minusDays(1)) {
            if (day.getDayOfWeek().getValue() > 5) continue;
            BigDecimal close = BigDecimal.valueOf(50 + (sessions - 1 - back) * step);
            bars.add(new DailyBar(day, close, close.add(BigDecimal.ONE), close.subtract(BigDecimal.ONE), close, null));
            back++;
        }
        return new DailySeries(instrument.isin(), instrument.id(), "", instrument.name(), instrument.wkn(),
                new Listing(new ListingId("home"), instrument.id(), "ETR", "Xetra", "EUR", BigDecimal.ONE), true, day, bars, NOW);
    }
}
