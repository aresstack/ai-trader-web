package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.OwnOrderBook;
import com.aresstack.aitrader.application.OwnOrderFeed;
import com.aresstack.aitrader.application.SecurityInformation;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.insider.InsiderStore;
import com.aresstack.aitrader.application.insider.InsiderTrades;
import com.aresstack.aitrader.application.insider.InsiderTradesPort;
import com.aresstack.aitrader.application.news.InventedNews;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.port.SecurityInfoPort;
import com.aresstack.aitrader.application.port.SecurityInfoStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.Candle;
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
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.alerts.Spot;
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
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsEvidence;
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
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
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

    @Test
    void aDateThatHasPassedStaysKnownUnlessItWasOnlyGuessed() {
        EventCalendar calendar = new EventCalendar(Clock.fixed(NOW, BERLIN));
        calendar.record(List.of(event(EventKind.EARNINGS_RELEASE, EventTiming.on(LocalDate.parse("2027-03-08"), MarketPhase.UNKNOWN, BERLIN), EventStatus.CONFIRMED),
                event(EventKind.GENERAL_MEETING, EventTiming.on(LocalDate.parse("2027-03-09"), MarketPhase.UNKNOWN, BERLIN), EventStatus.ESTIMATED),
                event(EventKind.EX_DIVIDEND, EventTiming.on(LocalDate.parse("2027-03-10"), MarketPhase.UNKNOWN, BERLIN), EventStatus.ESTIMATED)));
        assertEquals(List.of("dividend", "earnings"), new ComingDates(() -> Optional.of(calendar), ProductLinks::none, BERLIN).dates(SHARE).stream()
                .map(DateCondition.Due::what).sorted().toList());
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
        return OwnOrders.executed(state(book.orders(), changes)).stream().map(AlertSourcesTest::told).toList();
    }

    private static OwnOrderFeed.State state(List<BrokerOrder> orders, List<OwnOrderBook.Change> changes) {
        return new OwnOrderFeed.State(new AccountId("DEMO"), OwnOrderFeed.Status.LIVE, orders, changes, null);
    }

    private static String told(BrokerOrder order) {
        return OwnOrders.happening(order, NOW, id -> id.equals(SHARE.id()) ? SHARE.name() : "", "EUR").title();
    }

    @Test
    void whatWasExecutedWhileNobodyWatchedIsFoundInAFreshList() {
        Instant evening = NOW.minus(Duration.ofHours(15));
        BrokerOrder part = executedAt("1", OrderLifecycleStatus.CANCELED, evening.plusSeconds(60), "30");
        BrokerOrder all = executedAt("2", OrderLifecycleStatus.FILLED, evening.plusSeconds(3600), "40", "60.00");
        BrokerOrder before = executedAt("3", OrderLifecycleStatus.FILLED, evening.minusSeconds(60), "100");
        BrokerOrder open = order("4", OrderDraft.Side.BUY, "40", null, OrderLifecycleStatus.ACTIVE);
        OwnOrderFeed.State loaded = state(List.of(open, all, part, before), List.of());
        assertEquals(List.of("1", "2"), OwnOrders.executedSince(evening, loaded).stream().map(BrokerOrder::id).toList(), "the oldest first");
        assertEquals(evening.plusSeconds(3600), OwnOrders.executedAt(all));
        assertEquals(List.of(), OwnOrders.executed(loaded), "a fresh list has no changes to go by");

        // The same execution keeps its id, however it became known and however the broker writes the pieces.
        BrokerOrder live = executedAt("2", OrderLifecycleStatus.FILLED, NOW, "100");
        assertEquals(OwnOrders.happening(live, NOW, id -> "", "EUR").id(), OwnOrders.happening(all, NOW, id -> "", "EUR").id());
    }

    private static BrokerOrder executedAt(String id, OrderLifecycleStatus status, Instant time, String... pieces) {
        List<OrderExecution> executions = new ArrayList<>();
        for (String some : pieces) executions.add(new OrderExecution(new BigDecimal(some), new BigDecimal("48.20"), time, ExecutionBookingStatus.BOOKED));
        // Changed by somebody later on: that is not the time of the execution.
        return new BrokerOrder(id, SHARE.id(), "X", OrderDraft.Side.BUY, "LIMIT", new BigDecimal("100"), new BigDecimal("48.20"), null, "", status,
                OrderActionState.NONE, null, executions, time.minusSeconds(600), NOW);
    }

    // ---- news, insiders, analysts ---------------------------------------------------------------

    private static Alert alert(Instrument instrument, AlertCondition condition) {
        return new Alert("1", instrument, null, condition, "", "", "", true, null, true, false, NOW, null, AlertMemory.EMPTY, NOW, null);
    }

    private static Instrument subject(Instrument instrument) {
        return instrument.id().equals(TURBO.id()) ? SHARE : instrument;
    }

    /** A few minutes later, with what a source has told until then. */
    private static Situation situation(Alert alert, AlertMemory memory, List<Happening> happened) {
        return new Situation() {
            @Override public Instant time() { return NOW.plus(Duration.ofMinutes(5)); }
            @Override public ZoneId zone() { return BERLIN; }
            @Override public Alert alert() { return alert; }
            @Override public AlertMemory memory() { return memory; }
            @Override public Optional<Spot> price() { return Optional.empty(); }
            @Override public List<Candle> bars(AggregationPeriod period) { return List.of(); }
            @Override public boolean running(AggregationPeriod period) { return false; }
            @Override public List<Happening> happened() { return happened; }
        };
    }

    private static Headlines headlines(InventedNews news) {
        return new Headlines(() -> news, AlertSourcesTest::subject, Clock.fixed(NOW, BERLIN));
    }

    @Test
    void newsAboutTheUnderlyingAreNewsForItsWarrants() {
        InventedNews news = new InventedNews();
        news.entries = List.of(InventedNews.entry("1", NOW.minusSeconds(60), "Demo Industrie hebt die Prognose an", "Demo"),
                InventedNews.entry("2", NOW.minusSeconds(120), "Zollstreit mit den USA", "Demo"),
                InventedNews.entry("3", NOW.minusSeconds(180), "Ausblick auf die Woche", "Demo", "demo-a"),
                InventedNews.entry("4", NOW.minus(Duration.ofDays(3)), "Demo Industrie vor drei Tagen", "Demo"));
        List<Happening> read = headlines(news).read(List.of(alert(TURBO, new NewsCondition(List.of())), alert(SHARE, new NewsCondition(List.of())),
                alert(null, new NewsCondition(List.of("Zoll")))));
        assertEquals(List.of("SCARCE Demo Industrie AG", "alles"), news.asked, "one question for the share and its warrant");
        assertEquals(List.of("3", "2", "1"), read.stream().map(Happening::id).toList());
        assertTrue(read.getFirst().about(TURBO) && read.getFirst().about(SHARE));
        assertTrue(read.getLast().about(TURBO));
        assertFalse(read.get(1).about(SHARE), "a headline that names nobody is about nobody");
    }

    /** Only with an answer an alarm knows that nothing has happened. */
    @Test
    void whileNoSourceAnswersTheAlarmsAreToldSo() {
        InventedNews news = new InventedNews();
        news.entries = List.of(InventedNews.entry("1", NOW.minusSeconds(60), "Demo Industrie hebt die Prognose an", "Demo"));
        news.reached = false;
        List<Alert> waiting = List.of(alert(SHARE, new NewsCondition(List.of())));
        assertThrows(IllegalStateException.class, () -> headlines(news).read(waiting));
        assertThrows(IllegalStateException.class, () -> new Headlines(SecurityNews::none, AlertSourcesTest::subject, Clock.fixed(NOW, BERLIN)).read(waiting));
    }

    /** A report found on the web first gets the broker's id once he lists it as well. */
    @Test
    void aHeadlineIsToldOnceWhateverItIsCalledLater() {
        InventedNews news = new InventedNews();
        NewsEntry broker = InventedNews.entry("4711", NOW.plusSeconds(60), "Demo Industrie hebt die Prognose an", "Demo", "demo-a");
        NewsEvidence page = new NewsEvidence("comdirect-web", "4711", "", broker.headline().headline(), "https://example.com/4711", NOW.plusSeconds(60), null);
        NewsEntry first = new NewsEntry(new NewsHeadline("comdirect-web:4711", NOW.plusSeconds(60), broker.headline().headline(), "", List.of("demo-a")), List.of(page),
                List.of(), null, null, List.of(), "de", null, null);
        NewsEntry later = new NewsEntry(broker.headline(), List.of(broker.evidence().getFirst(), page), List.of(), null, null, List.of(), "de", null, null);
        NewsCondition condition = new NewsCondition(List.of());
        Alert alert = alert(SHARE, condition);
        news.entries = List.of(first);
        Finding told = condition.check(situation(alert, AlertMemory.EMPTY, headlines(news).read(List.of(alert))));
        assertTrue(told.hit().isPresent());
        news.entries = List.of(later);
        assertTrue(condition.check(situation(alert, told.memory(), headlines(news).read(List.of(alert)))).hit().isEmpty(), "the same report again");
        news.entries = List.of(later, InventedNews.entry("4712", NOW.plusSeconds(120), "Demo Industrie baut neues Werk", "Demo", "demo-a"));
        assertTrue(condition.check(situation(alert, told.memory(), headlines(news).read(List.of(alert)))).hit().isPresent());
    }

    private static List<Alert> listed(int count, AlertCondition condition) {
        List<Alert> alerts = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            Instrument share = new Instrument("demo-" + i, "Demowert" + i + " AG", "Demo", "USD", "", "", BigDecimal.ONE, List.of());
            Alert alert = alert(share, condition);
            alerts.add(new Alert("a" + i, share, null, condition, "", "", "list:mine:" + share.id(), true, null, true, false, alert.created(), null, null, null, null));
        }
        return alerts;
    }

    @Test
    void aLongListReadsTheNewsAboutAnythingInsteadOfAskingForEachOfThem() {
        InventedNews news = new InventedNews();
        news.entries = List.of(InventedNews.entry("1", NOW.minusSeconds(60), "Demowert7 hebt die Prognose an", "Demo"),
                InventedNews.entry("2", NOW.minusSeconds(120), "Ausblick auf die Woche", "Demo", "demo-3"));
        Headlines headlines = headlines(news);
        List<Alert> many = listed(30, new NewsCondition(List.of()));
        List<Happening> read = headlines.read(many);
        assertEquals(List.of("alles"), news.asked);
        assertEquals(List.of("a3"), many.stream().filter(alert -> read.getFirst().about(alert.instrument())).map(Alert::id).toList());
        assertEquals(List.of("a7"), many.stream().filter(alert -> read.getLast().about(alert.instrument())).map(Alert::id).toList());
        news.asked.clear();
        many.add(alert(SHARE, new NewsCondition(List.of())));
        headlines.read(many);
        assertEquals(List.of("SCARCE Demo Industrie AG", "alles"), news.asked, "who has an alarm of its own is asked for by itself");
        news.asked.clear();
        headlines.read(many.subList(0, 5));
        assertEquals(6, news.asked.size(), "a short one can ask for each");
    }

    @Test
    void theInsiderRegisterIsAskedForAFewCompaniesAtATime() {
        List<String> asked = new ArrayList<>();
        InsiderTradesPort port = new InsiderTradesPort() {
            @Override public String provider() { return "demo"; }
            @Override public String label() { return "Demo"; }
            @Override public List<InsiderTransaction> load(String symbol, Set<String> known) {
                asked.add(symbol);
                return List.of();
            }
        };
        InsiderTrades trades = new InsiderTrades(port, InsiderStore.inMemory(), instrument -> new SymbolMatch(instrument.id().equals("demo-0") ? "" : instrument.id(), true, ""),
                Clock.fixed(NOW, BERLIN), Duration.ZERO);
        InsiderReports reports = new InsiderReports(() -> Optional.of(trades), AlertSourcesTest::subject);
        List<Alert> many = listed(30, new InsiderCondition(InsiderCondition.Trade.ANY));
        reports.read(many);
        assertEquals(12, asked.size());
        assertEquals("keine Insidermeldungen für diesen Wert", reports.missing(many.getFirst()));
        assertEquals("", reports.missing(many.get(1)));
        assertEquals("Insidermeldungen werden gelesen", reports.missing(many.getLast()));
        reports.read(many);
        reports.read(many);
        assertEquals(29, Set.copyOf(asked).size(), "every one has its turn");
        assertTrue(many.stream().skip(1).allMatch(alert -> reports.missing(alert).isEmpty()));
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
        assertEquals(List.of("Demo Erika, Finanzvorstand, 1,3 Mio. $ buy", "Demo Erika, Finanzvorstand sell"),
                reports.stream().map(report -> report.title() + " " + report.detail(InsiderCondition.SIDE)).toList());
        assertTrue(reports.getFirst().about(TURBO));
    }

    @Test
    void theInsiderReportsSayWhyTheyHaveNothing() {
        boolean[] known = {false}, answers = {false};
        InsiderTradesPort port = new InsiderTradesPort() {
            @Override public String provider() { return "demo"; }
            @Override public String label() { return "Demo"; }
            @Override public List<InsiderTransaction> load(String symbol, Set<String> before) {
                if (!answers[0]) throw new IllegalStateException("nicht erreichbar");
                return List.of();
            }
        };
        InsiderTrades trades = new InsiderTrades(port, InsiderStore.inMemory(), instrument -> new SymbolMatch(known[0] ? "DEMO" : "", known[0], ""),
                Clock.fixed(NOW, BERLIN), null);
        InsiderReports reports = new InsiderReports(() -> Optional.of(trades), AlertSourcesTest::subject);
        Alert alert = alert(TURBO, new InsiderCondition(InsiderCondition.Trade.ANY));
        assertEquals("", reports.missing(alert), "nobody has asked yet");
        reports.read(List.of(alert));
        assertEquals("keine Insidermeldungen für diesen Wert", reports.missing(alert));
        known[0] = true;
        reports.read(List.of(alert));
        assertEquals("Quelle antwortet nicht", reports.missing(alert));
        answers[0] = true;
        trades.load(SHARE, true);
        reports.read(List.of(alert));
        assertEquals("", reports.missing(alert), "nothing reported is an answer");
    }

    private static InsiderTransaction line(String report, int number, InsiderTransactionType type, String value, boolean derivative) {
        return new InsiderTransaction(report, number, "DEMO", "DEMO ERIKA", "", "EVP and Chief Financial Officer", type, "P", null, null,
                value == null ? null : new BigDecimal(value), "USD", null, null, NOW, "", false, null, derivative);
    }

    /** The company data of the program with a page of ratings the test writes. */
    private static final class Ratings implements SecurityInfoPort, SecurityInfoStore {
        final List<String> asked = new ArrayList<>();
        final Map<String, AnalystOpinions> kept = new HashMap<>();
        final SecurityInformation information = new SecurityInformation(this, this, () -> null);
        List<AnalystRating> calls = List.of();
        boolean login = true, answers = true;
        Instant now = NOW;

        final AnalystRatings source = new AnalystRatings(() -> information, AlertSourcesTest::subject, new Clock() {
            @Override public ZoneId getZone() { return BERLIN; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        });

        /** What the source says at a time in Berlin. */
        List<Happening> at(String berlin, Alert... waiting) {
            now = LocalDateTime.parse(berlin).atZone(BERLIN).toInstant();
            return source.read(List.of(waiting));
        }

        @Override public boolean authenticated() { return login; }

        @Override public AnalystOpinions collectAnalysts(String isin) {
            asked.add(isin);
            return new AnalystOpinions(isin, "", now, "Demo", "", answers ? DataAvailability.AVAILABLE : DataAvailability.ERROR, login, null, calls, null);
        }

        @Override public Optional<AnalystOpinions> latestAnalysts(String isin) { return Optional.ofNullable(kept.get(isin)); }
        @Override public List<AnalystOpinions> analystHistory(String isin) { return latestAnalysts(isin).stream().toList(); }
        @Override public void appendAnalysts(AnalystOpinions snapshot) { kept.put(snapshot.isin(), snapshot); }
        @Override public SecurityFundamentals collectFundamentals(String isin) { throw new UnsupportedOperationException(); }
        @Override public Optional<SecurityFundamentals> latestFundamentals(String isin) { return Optional.empty(); }
        @Override public List<SecurityFundamentals> fundamentalsHistory(String isin) { return List.of(); }
        @Override public void appendFundamentals(SecurityFundamentals snapshot) { }
    }

    private static AnalystRating call(String house, String day) {
        return new AnalystRating(house, LocalDate.parse(day), null, "Overweight", null, new BigDecimal("120.00"), "EUR", "");
    }

    @Test
    void anAnalystsCallKeepsItsIdentityFromOneLookToTheNext() {
        Ratings ratings = new Ratings();
        ratings.calls = List.of(call("Demo Bank", "2027-03-09"));
        List<Happening> first = ratings.at("2027-03-10T10:00", alert(TURBO, new AnalystCondition()));
        assertEquals("Demo Bank: Kaufen, Kursziel 120,00 €", first.getFirst().title());
        assertTrue(first.getFirst().about(TURBO));
        assertEquals(Optional.of(LocalDate.parse("2027-03-09")), first.getFirst().day());
        assertEquals(first.getFirst().id(), ratings.at("2027-03-10T12:00", alert(SHARE, new AnalystCondition())).getFirst().id());
    }

    @Test
    void ratingsAreReadEveryHourOfTheWorkingDay() {
        Ratings ratings = new Ratings();
        Alert alert = alert(SHARE, new AnalystCondition());
        ratings.at("2027-03-10T10:00", alert);
        ratings.at("2027-03-10T10:30", alert);
        assertEquals(1, ratings.asked.size());
        ratings.calls = List.of(call("Demo Bank", "2027-03-10"));
        assertEquals(1, ratings.at("2027-03-10T11:00", alert).size(), "whatever the windows are content with");
        ratings.at("2027-03-10T20:30", alert);
        assertEquals(3, ratings.asked.size());
        ratings.at("2027-03-10T23:00", alert);
        ratings.at("2027-03-11T06:30", alert);
        assertEquals(3, ratings.asked.size(), "nobody publishes any at night");
        ratings.at("2027-03-11T07:00", alert);
        assertEquals(4, ratings.asked.size());
        ratings.at("2027-03-12T20:45", alert);
        ratings.at("2027-03-13T12:00", alert);
        assertEquals(5, ratings.asked.size(), "nor on a Saturday");
        ratings.at("2027-03-13T20:00", alert);
        assertEquals(6, ratings.asked.size(), "but once a day it is asked all the same");
    }

    @Test
    void ofManySharesTheLongestUnreadComeFirst() {
        Ratings ratings = new Ratings();
        List<Alert> alerts = new ArrayList<>();
        for (int i = 1; i <= 8; i++) {
            Instrument share = new Instrument("demo-" + i, "Demo " + i, "Demo", "EUR", "DEMO0000010" + i, "", BigDecimal.ONE, List.of());
            Alert alert = alert(share, new AnalystCondition());
            alerts.add(new Alert("a" + i, share, null, alert.condition(), "", "", "", true, null, true, false, NOW, null, AlertMemory.EMPTY, NOW, null));
        }
        ratings.at("2027-03-10T10:00", alerts.toArray(Alert[]::new));
        assertEquals(6, ratings.asked.size(), "each takes the computer some seconds");
        List<Alert> unread = alerts.stream().filter(alert -> !ratings.source.missing(alert).isEmpty()).toList();
        assertEquals(List.of("Bewertungen werden gelesen", "Bewertungen werden gelesen"), unread.stream().map(ratings.source::missing).toList());
        ratings.at("2027-03-10T10:30", alerts.toArray(Alert[]::new));
        assertEquals(unread.stream().map(alert -> alert.instrument().isin()).sorted().toList(), ratings.asked.subList(6, 8).stream().sorted().toList());
        assertTrue(alerts.stream().allMatch(alert -> ratings.source.missing(alert).isEmpty()));
    }

    @Test
    void theRatingsSayWhyThereAreNone() {
        Ratings ratings = new Ratings();
        Alert alert = alert(SHARE, new AnalystCondition());
        ratings.login = false;
        ratings.at("2027-03-10T10:00", alert);
        assertEquals("Bewertungen erst nach der Anmeldung", ratings.source.missing(alert));
        assertTrue(ratings.asked.isEmpty());
        ratings.login = true;
        ratings.answers = false;
        ratings.at("2027-03-10T10:01", alert);
        assertEquals("Quelle antwortet nicht", ratings.source.missing(alert));
        ratings.answers = true;
        ratings.at("2027-03-10T10:31", alert);
        assertEquals("", ratings.source.missing(alert), "a share nobody has rated so far may be rated tomorrow");
        ratings.answers = false;
        ratings.at("2027-03-10T12:00", alert);
        assertEquals("Quelle antwortet nicht", ratings.source.missing(alert), "also when an earlier reading is kept");
    }
}
