package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.insider.InsiderStore;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.ExecutionBookingStatus;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.OrderActionState;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.OrderExecution;
import com.aresstack.aitrader.domain.OrderLifecycleStatus;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.AnalystCondition;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NearOrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;
import com.aresstack.aitrader.domain.insider.InsiderTransactionType;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the rest of the program knows, as the alarms see it. */
class AlertSourcesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2027-03-10T09:00:00Z");
    private static final Instrument SHARE = new Instrument("demo-a", "Demo Industrie AG", "Demo", "EUR", "DEMO00000001", "DEMO01", BigDecimal.ONE, List.of());
    private static final Instrument TURBO = new Instrument("demo-t", "Demo Turbo Long", "Demo", "EUR", "DEMO00000009", "DEMO09", BigDecimal.ONE, List.of());
    private static final Listing VENUE = new Listing(new ListingId("demo-a.X"), "demo-a", "X", "Demo", "EUR", BigDecimal.ONE);

    // ---- products -------------------------------------------------------------------------------

    private static DerivativeTerms terms(ProductType type, String barrier) {
        return new DerivativeTerms(new InstrumentRef(TURBO.id(), TURBO.isin(), TURBO.wkn(), TURBO.name()), type, Optional.empty(), "EUR", "EUR",
                new BigDecimal("80"), null, barrier == null ? null : new BigDecimal(barrier), new BigDecimal("0.1"), LocalDate.parse("2027-06-16"),
                null, null, false, false, "Demo Emittent", Set.of(), "Demo", NOW);
    }

    private static ProductLinks links(ProductLink turbo) {
        ProductLinks none = ProductLinks.none();
        return new ProductLinks() {
            @Override public ProductLink find(Instrument instrument) { return instrument.id().equals(TURBO.id()) ? turbo : none.find(instrument); }
            @Override public List<ProductLink> on(Instrument underlying) { return List.of(); }
            @Override public Subscription onChange(Consumer<ProductLink> listener) { return () -> { }; }
            @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) { }
            @Override public void choose(Instrument product, Instrument underlying) { }
        };
    }

    private static ProductLink known(ProductType type, String barrier) {
        return ProductLink.searching(TURBO).withTerms(terms(type, barrier), Optional.empty(), NOW).to(SHARE, Optional.of(VENUE));
    }

    @Test
    void theBarrierOfAKnockOutIsComparedWithItsUnderlying() {
        KnockOutCondition.Barrier lower = new ProductBarriers(() -> links(known(ProductType.TURBO_LONG, "82.5"))).barrier(TURBO).orElseThrow();
        assertEquals(new KnockOutCondition.Barrier(VENUE, "Demo Industrie AG", new BigDecimal("82.5"), true), lower);
        assertFalse(new ProductBarriers(() -> links(known(ProductType.TURBO_SHORT, "120"))).barrier(TURBO).orElseThrow().lower());
        assertTrue(new ProductBarriers(() -> links(known(ProductType.CLASSIC_CALL, null))).barrier(TURBO).isEmpty(), "a warrant is not knocked out");
        assertTrue(new ProductBarriers(() -> links(ProductLink.searching(TURBO))).barrier(TURBO).isEmpty());
        assertTrue(new ProductBarriers(ProductLinks::none).barrier(SHARE).isEmpty());
    }

    @Test
    void aProductTakesTheDatesOfWhatMovesItAndHasItsOwnEnd() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, BERLIN));
        calendar.record(List.of(
                event(EventKind.EARNINGS_RELEASE, EventTiming.on(LocalDate.parse("2027-03-11"), MarketPhase.BEFORE_OPEN, BERLIN), EventStatus.CONFIRMED),
                event(EventKind.GENERAL_MEETING, EventTiming.at(LocalDate.parse("2027-05-04"), LocalTime.of(10, 0), BERLIN), EventStatus.ESTIMATED),
                event(EventKind.DIVIDEND_PAYMENT, EventTiming.on(LocalDate.parse("2027-05-08"), MarketPhase.UNKNOWN, BERLIN), EventStatus.CONFIRMED)));
        List<DateCondition.Due> dates = new ComingDates(() -> Optional.of(calendar), () -> links(known(ProductType.CLASSIC_CALL, null)), BERLIN).dates(TURBO);
        assertEquals(List.of("earnings 2027-03-11 Quartalszahlen (vor Börsenbeginn)",
                        "meeting 2027-05-04 Hauptversammlung (um 10:00 Uhr, geschätzter Termin)", "expiry 2027-06-16 Verfall ()"),
                dates.stream().map(due -> due.what() + " " + due.date() + " " + due.label() + " (" + due.hint() + ")").sorted(
                        java.util.Comparator.comparing(text -> text.replaceAll("^\\w+ ", ""))).toList());
        assertTrue(new ComingDates(Optional::empty, ProductLinks::none, BERLIN).dates(SHARE).isEmpty(), "without a calendar nothing is known");
    }

    private static MarketEvent event(EventKind kind, EventTiming timing, EventStatus status) {
        return MarketEvent.of(kind, EventSubject.ofIsin(SHARE.isin()), timing, status, EventSource.of("Demo", NOW));
    }

    // ---- orders ---------------------------------------------------------------------------------

    private static BrokerOrder order(String id, OrderDraft.Side side, String limit, String stop, OrderLifecycleStatus status, String... executed) {
        List<OrderExecution> executions = new ArrayList<>();
        for (String pieces : executed) executions.add(new OrderExecution(new BigDecimal(pieces), new BigDecimal("48.20"), NOW, ExecutionBookingStatus.values()[0]));
        return new BrokerOrder(id, SHARE.id(), "X", side, "LIMIT", new BigDecimal("100"), limit == null ? null : new BigDecimal(limit),
                stop == null ? null : new BigDecimal(stop), "", status, OrderActionState.values()[0], null, executions, NOW, NOW);
    }

    @Test
    void onlyOpenOrdersWithAPriceAreWaitedFor() {
        OwnOrders orders = new OwnOrders(() -> List.of(
                order("1", OrderDraft.Side.BUY, "95", null, OrderLifecycleStatus.ACTIVE),
                order("2", OrderDraft.Side.SELL, "88", "90", OrderLifecycleStatus.UNTRIGGERED),
                order("3", OrderDraft.Side.BUY, "70", null, OrderLifecycleStatus.CANCELED),
                order("4", OrderDraft.Side.BUY, null, null, OrderLifecycleStatus.ACTIVE)));
        assertEquals(List.of(new NearOrderCondition.Order("1", new BigDecimal("95"), "Kauf, Limit 95,00"),
                new NearOrderCondition.Order("2", new BigDecimal("90"), "Verkauf, Stopp 90,00")), orders.open(SHARE));
        assertTrue(orders.open(TURBO).isEmpty());
    }

    @Test
    void anExecutionIsToldInTheUsersWords() {
        OwnOrderBook book = new OwnOrderBook();
        book.replace(List.of(order("1", OrderDraft.Side.BUY, "48.20", null, OrderLifecycleStatus.ACTIVE)));
        assertEquals(List.of("Kauf 30 von 100 Stück Demo Industrie AG zu 48,20 €"),
                executed(book, order("1", OrderDraft.Side.BUY, "48.20", null, OrderLifecycleStatus.ACTIVE, "30")));
        assertEquals(List.of("Kauf 100 Stück Demo Industrie AG zu 48,20 €"),
                executed(book, order("1", OrderDraft.Side.BUY, "48.20", null, OrderLifecycleStatus.FILLED, "30", "70")));
        assertEquals(List.of(), executed(book, order("1", OrderDraft.Side.BUY, "48.20", null, OrderLifecycleStatus.FILLED, "30", "70")));
        assertEquals(List.of(), executed(book, order("2", OrderDraft.Side.BUY, "48.20", null, OrderLifecycleStatus.ACTIVE)), "an order alone is no execution");
    }

    private static List<String> executed(OwnOrderBook book, BrokerOrder order) {
        List<OwnOrderBook.Change> changes = book.replace(List.of(order));
        return OwnOrders.executed(new OwnOrderFeed.State(new AccountId("DEMO"), OwnOrderFeed.Status.LIVE, book.orders(), changes, null),
                id -> id.equals(SHARE.id()) ? SHARE.name() : "", "EUR", NOW).stream().map(Happening::title).toList();
    }

    // ---- news, insiders, analysts ---------------------------------------------------------------

    private static Alert alert(Instrument instrument, AlertCondition condition) {
        return new Alert("1", instrument, null, condition, "", "", "", true, null, true, false, NOW, null, AlertMemory.EMPTY, NOW, null);
    }

    private static Instrument subject(Instrument instrument) {
        return instrument.id().equals(TURBO.id()) ? SHARE : instrument;
    }

    @Test
    void newsAboutTheUnderlyingAreNewsForItsWarrants() {
        List<String> asked = new ArrayList<>();
        Headlines headlines = new Headlines((since, about) -> {
            asked.add(about == null ? "alles" : about.name());
            return List.of(new NewsHeadline("1", NOW.minusSeconds(60), "Demo Industrie hebt die Prognose an", "Demo"),
                    new NewsHeadline("2", NOW.minusSeconds(120), "Zollstreit mit den USA", "Demo"),
                    new NewsHeadline("3", NOW.minusSeconds(180), "Ausblick auf die Woche", "Demo", List.of("demo-a")),
                    new NewsHeadline("4", NOW.minus(Duration.ofDays(3)), "Demo Industrie vor drei Tagen", "Demo"));
        }, AlertSourcesTest::subject, Clock.fixed(NOW, BERLIN));
        List<Happening> read = headlines.read(List.of(alert(TURBO, new NewsCondition(List.of())), alert(SHARE, new NewsCondition(List.of())),
                alert(null, new NewsCondition(List.of("Zoll")))));
        assertEquals(List.of("Demo Industrie AG", "alles"), asked, "one question for the share and its warrant");
        assertEquals(List.of("3", "2", "1"), read.stream().map(Happening::id).toList());
        assertTrue(read.getFirst().about(TURBO) && read.getFirst().about(SHARE));
        assertTrue(read.getLast().about(TURBO));
        assertFalse(read.get(1).about(SHARE), "a headline that names nobody is about nobody");
    }

    @Test
    void aCompanyIsRecognisedByItsNameAsAWord() {
        assertTrue(Headlines.names("Demo-Aktie springt an", "Demo"));
        assertTrue(Headlines.names("Demos neuer Chef", "Demo"));
        assertFalse(Headlines.names("Demokratie im Wandel", "Demo"));
        assertFalse(Headlines.names("Die AG im Blick", "AG"), "too short to mean anything");
    }

    @Test
    void theLinesOfOneReportAreOneMessage() {
        List<InsiderTransaction> lines = List.of(line("r1", 1, InsiderTransactionType.PURCHASE, "400000", false),
                line("r1", 2, InsiderTransactionType.PURCHASE, "850000", false), line("r1", 3, InsiderTransactionType.GRANT, "1", false),
                line("r2", 1, InsiderTransactionType.SALE, null, false), line("r3", 1, InsiderTransactionType.PURCHASE, "5", true));
        InsiderTradesPort port = new InsiderTradesPort() {
            @Override public String provider() { return "demo"; }
            @Override public String label() { return "Demo"; }
            @Override public List<InsiderTransaction> load(String symbol, Set<String> known) { return lines; }
        };
        InsiderTrades trades = new InsiderTrades(port, InsiderStore.inMemory(), instrument -> new SymbolMatch("DEMO", true, ""), Clock.fixed(NOW, BERLIN), null);
        List<Happening> reports = new InsiderReports(() -> Optional.of(trades), AlertSourcesTest::subject)
                .read(List.of(alert(TURBO, new InsiderCondition(InsiderCondition.Trade.ANY))));
        assertEquals(List.of("Erika Demo, Vorstand, 1,3 Mio. $ buy", "Erika Demo, Vorstand sell"),
                reports.stream().map(report -> report.title() + " " + report.detail(InsiderCondition.SIDE)).toList());
        assertTrue(reports.getFirst().about(TURBO));
    }

    private static InsiderTransaction line(String report, int number, InsiderTransactionType type, String value, boolean derivative) {
        return new InsiderTransaction(report, number, "DEMO", "Erika Demo", "", "Vorstand", type, "P", null, null,
                value == null ? null : new BigDecimal(value), "USD", null, null, NOW, "", false, null, derivative);
    }

    @Test
    void anAnalystsCallKeepsItsIdentityFromOneLookToTheNext() {
        AnalystRating call = new AnalystRating("Demo Bank", LocalDate.parse("2027-03-09"), null, "Overweight", null, new BigDecimal("120.00"), "EUR", "");
        AnalystRatings ratings = new AnalystRatings(isin -> Optional.of(new AnalystOpinions(isin, "", NOW, "Demo", "", DataAvailability.AVAILABLE, true, null,
                List.of(call), "")), AlertSourcesTest::subject);
        List<Happening> first = ratings.read(List.of(alert(TURBO, new AnalystCondition())));
        assertEquals("Demo Bank: Kaufen, Kursziel 120,00 €", first.getFirst().title());
        assertTrue(first.getFirst().about(TURBO));
        assertEquals(first.getFirst().id(), ratings.read(List.of(alert(SHARE, new AnalystCondition()))).getFirst().id());
    }
}
