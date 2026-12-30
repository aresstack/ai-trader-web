package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertStore;
import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.chart.PriceLines.Kind;
import com.aresstack.aitrader.application.chart.PriceLines.Line;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanChange;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The prices of a plan outside its window: watched by alarms, drawn into the charts, dragged there. */
class PlanAlarmsTest {
    private static final Instrument SHARE = new Instrument("DEMO-A", "Demo Industrie AG", "Aktie", "EUR", "", "DEMOA1", BigDecimal.ONE, List.of());
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call 110", "Optionsschein", "EUR", "", "DEMOW1", BigDecimal.ONE, List.of());
    private static final Listing XETRA = venue("DEMO-A", "XETRA", "EUR"), NEW_YORK = venue("DEMO-A", "DEMO-NYS", "USD"), STUTTGART = venue("DEMO-W", "DEMO-STU", "EUR");
    private static final LocalDate LAST_DAY = LocalDate.of(2026, 3, 20);

    private Instant now = TradingFixtures.NOW;
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<Alert> hits = new ArrayList<>();
    private final List<List<Alert>> announced = new ArrayList<>();
    private final List<String> problems = new ArrayList<>();
    private final TradePlans plans = PlanModule.plans(TradingEnvironment.forTest(TradingMode.DEMO, clock), TradePlanStore.inMemory(), TradingData.unavailable(TradingMode.DEMO, "Test"));
    private final PriceLines charts = new PriceLines();
    private Consumer<MarketDataSnapshot> quotes = quote -> { };
    private AlertDesk desk;
    private PlanAlarms alarms;
    /** What the calculation says: pieces so that the loss at the stop is the one allowed. */
    private boolean calculable = true;

    private static Listing venue(String instrument, String exchange, String currency) {
        return new Listing(new ListingId(instrument + "." + exchange), instrument, exchange, exchange, currency, BigDecimal.ONE);
    }

    @BeforeEach void desk() {
        AlertMarket market = new AlertMarket() {
            @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
                quotes = onQuote;
                return () -> quotes = quote -> { };
            }
            @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) { return new HistoricalDataSnapshot(listing, request.period(), List.of(), null, null); }
            @Override public Optional<Listing> venue(Instrument instrument) { return Optional.of(XETRA); }
            @Override public TradingCalendar calendar(Listing listing) { return TradingCalendar.weekdays(ZoneOffset.UTC, LocalTime.MIN, LocalTime.MAX, Set.of()); }
        };
        AlertStore nowhere = new AlertStore() {
            @Override public List<Stored> load() { return List.of(); }
            @Override public void save(List<Stored> alerts) { }
        };
        desk = new AlertDesk(new AlertKinds().register(new PriceCondition.Kind()), nowhere, market, clock, Runnable::run);
        desk.onHit(hits::addAll);
        desk.onAdded(announced::add);
        desk.start();
        alarms = new PlanAlarms(plans, () -> Optional.of(desk));
    }

    private void trades(String price) {
        now = now.plusSeconds(10);
        quotes.accept(new MarketDataSnapshot(XETRA, "realtime", Optional.of(new MarketDataSnapshot.Quote(n(price), BigDecimal.TEN, now)), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), now));
    }

    private static BigDecimal n(String value) {
        return new BigDecimal(value);
    }

    private static PlanLevels levels(String entry, String stop, String target) {
        return new PlanLevels(n(entry), n(stop), n(target), "EUR", "XETRA", Money.eur("100"), n("20"));
    }

    private static Thesis thesis(LocalDate deadline, Direction direction) {
        return new Thesis("Demo Industrie erholt sich", null, TradingFixtures.NOW, "", "", "", "", List.of(), direction, null, null, deadline, "", 14, Thesis.Origin.MANUAL);
    }

    private TradePlan plan(PlanLevels levels) {
        return plan(levels, null);
    }

    private TradePlan plan(PlanLevels levels, InstrumentRef product) {
        now = now.plusSeconds(1);
        return plans.open(InstrumentRef.of(SHARE), thesis(LAST_DAY, Direction.LONG), TradePlan.OpenedFrom.CHART,
                new PlanChange(null, null, null, product, null, null, null, null, null, levels));
    }

    private PriceCondition condition(TradePlan plan, String which) {
        return (PriceCondition) desk.find("plan:" + plan.id().value() + ":" + which).orElseThrow().condition();
    }

    // ---- alarms ----

    @Test void allThreePricesAreWatchedAndTheUserIsToldOnce() {
        TradePlan plan = plan(levels("100", "95", "110"));
        assertEquals(EnumSet.allOf(PlanPrice.class), alarms.set(plan, SHARE, XETRA, n("103")));
        assertEquals(1, announced.size());
        assertEquals(3, announced.getFirst().size());
        assertEquals(PriceCondition.Side.BELOW, condition(plan, "entry").side(), "the entry lies below the price, so it has to fall there");
        trades("103");
        trades("99.90");
        assertEquals(List.of("Der Einstieg aus deinem Handelsplan ist erreicht."), hits.stream().map(Alert::note).toList());
        assertEquals("Handelsplan", hits.getFirst().by());
        assertEquals(EnumSet.of(PlanPrice.STOP, PlanPrice.TARGET), alarms.on(plan.id()));
        trades("94.80");
        assertEquals("Der Stopp aus deinem Handelsplan ist erreicht, die Idee ist damit hinfällig.", hits.getLast().note());
    }

    @Test void whereThePriceStandsAlreadyNobodyHasToWait() {
        TradePlan plan = plan(levels("100", "95", "110"));
        assertEquals(EnumSet.of(PlanPrice.STOP, PlanPrice.TARGET), alarms.set(plan, SHARE, XETRA, n("100.10")));
        assertTrue(alarms.set(plan, SHARE, XETRA, n("98")).contains(PlanPrice.ENTRY), "asked again later, there is a way to go");
        assertEquals(PriceCondition.Side.ABOVE, condition(plan, "entry").side());
        assertEquals(3, desk.all().size(), "set twice they are still three");
    }

    @Test void theyGoAlongWithThePlan() {
        TradePlan plan = plan(levels("100", "95", "110"));
        alarms.set(plan, SHARE, XETRA, n("103"));
        trades("103");
        plans.revise(plan.id(), PlanChange.levels(levels("100", "97", "110")), "");
        assertEquals(n("97"), condition(plan, "stop").price());
        assertEquals(n("110"), condition(plan, "target").price());
        trades("96.90");
        assertEquals(2, hits.size(), "on the way down it has passed the entry and the new stop");
        // What has gone off is over; a new stop is no reason to start again by itself.
        plans.revise(plan.id(), PlanChange.levels(levels("100", "90", "110")), "");
        assertEquals(n("97"), condition(plan, "stop").price());
        assertEquals(EnumSet.of(PlanPrice.TARGET), alarms.on(plan.id()));
    }

    @Test void theEntryCountsAsLongAsThePlanHasTime() {
        TradePlan plan = plan(levels("100", "95", "110"));
        alarms.set(plan, SHARE, XETRA, n("103"));
        Alert entry = desk.find("plan:" + plan.id().value() + ":entry").orElseThrow();
        assertEquals(Instant.parse("2026-03-20T23:00:00Z"), entry.until());
        assertNull(desk.find("plan:" + plan.id().value() + ":stop").orElseThrow().until(), "what was bought still has its stop");
        plans.revise(plan.id(), PlanChange.thesis(thesis(LAST_DAY.plusDays(7), Direction.LONG)), "Mehr Zeit");
        assertEquals(Instant.parse("2026-03-27T23:00:00Z"), desk.find(entry.key()).orElseThrow().until());
        plans.revise(plan.id(), PlanChange.state(ThesisState.EXPIRED), "Zeit abgelaufen");
        assertEquals(EnumSet.of(PlanPrice.STOP, PlanPrice.TARGET), alarms.on(plan.id()));
        plans.revise(plan.id(), PlanChange.state(ThesisState.CLOSED), "Verkauft");
        assertTrue(desk.all().isEmpty());
    }

    @Test void switchedOffTheyAreGone() {
        TradePlan plan = plan(levels("100", "95", "110")), other = plan(levels("90", "80", "120"));
        alarms.set(plan, SHARE, XETRA, n("103"));
        alarms.set(other, SHARE, XETRA, n("103"));
        alarms.remove(plan.id());
        assertTrue(alarms.on(plan.id()).isEmpty());
        assertEquals(3, desk.all().size(), "the other plan keeps its own");
    }

    @Test void withoutAnAlarmDeskNothingBreaks() {
        try (PlanAlarms none = new PlanAlarms(plans, Optional::empty)) {
            TradePlan plan = plan(levels("100", "95", "110"));
            assertFalse(none.possible());
            assertTrue(none.on(plan.id()).isEmpty());
            none.remove(plan.id());
            none.onChange(() -> { }).close();
        }
    }

    // ---- lines ----

    private PlanPriceLines lines(CurrencyRates rates) {
        PlanMoves moves = new PlanMoves(plans, (plan, levels) -> size(levels), clock);
        return new PlanPriceLines(plans, alarms, moves, plan -> size(plan.current().levels().orElseThrow()), charts, rates, clock, Runnable::run, problems::add);
    }

    /** A made up product: a tenth of the way the share is above 80. */
    private PlanSize size(PlanLevels levels) {
        if (!calculable) throw new IllegalStateException("Es gibt gerade keinen Kurs.");
        BigDecimal pieces = BigDecimal.valueOf((int) (100 / levels.entry().subtract(levels.stop()).doubleValue()));
        return new PlanSize(pieces, worth(levels.entry()), worth(levels.stop()), worth(levels.target()), "EUR", Money.eur("1"), Money.eur("1"), Money.eur("1"), false, null);
    }

    private static BigDecimal worth(BigDecimal share) {
        return share.subtract(n("80")).movePointLeft(1);
    }

    private static CurrencyRates dollars() {
        return new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) {
                return from.equals(to) ? CurrencyRates.none().rate(from, to) : Optional.of(new ExchangeRate(from, to, n(from.equals("EUR") ? "1.25" : "0.8"),
                        ExchangeRate.Kind.REFERENCE, LocalDate.of(2026, 3, 2), TradingFixtures.NOW, "Test", DataQuality.LIVE));
            }
            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
            @Override public String missing(String from, String to) { return ""; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
    }

    private List<String> drawn(Instrument instrument, Listing listing) {
        return charts.lines(instrument, listing).stream().map(shown -> shown.line().label() + " @ " + shown.line().price().toPlainString()).toList();
    }

    private Line line(Kind kind) {
        return charts.lines(SHARE, XETRA).stream().map(PriceLines.Shown::line).filter(line -> line.kind() == kind).findFirst().orElseThrow();
    }

    private void drag(Kind kind, String price) {
        PriceLines.Shown shown = charts.lines(SHARE, XETRA).stream().filter(one -> one.line().kind() == kind).findFirst().orElseThrow();
        shown.source().moved(shown.line(), SHARE, XETRA, n(price));
    }

    @Test void theChartOfTheShareShowsThePlanAndWhatIsWatched() {
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            assertTrue(charts.lines(SHARE, XETRA).isEmpty());
            TradePlan plan = plan(levels("100", "95", "110"));
            assertEquals(List.of("Plan: Einstieg @ 100", "Plan: Stopp @ 95", "Plan: Ziel @ 110"), drawn(SHARE, XETRA));
            assertTrue(charts.lines(SHARE, XETRA).stream().allMatch(shown -> shown.line().movable()));
            alarms.set(plan, SHARE, XETRA, n("100"));
            assertEquals(List.of("Plan: Einstieg @ 100", "Plan: Stopp mit Alarm @ 95", "Plan: Ziel mit Alarm @ 110"), drawn(SHARE, XETRA));
            assertTrue(desk.all().stream().allMatch(alarms::drawn), "these alarms need no lines of their own");
            Alert stop = desk.find("plan:" + plan.id().value() + ":stop").orElseThrow();
            desk.move(stop.id(), n("94"));
            assertFalse(alarms.drawn(desk.find(stop.id()).orElseThrow()), "somewhere else than the plan it has its own line again");
            plans.revise(plan.id(), PlanChange.state(ThesisState.CLOSED), "Verkauft");
            assertTrue(charts.lines(SHARE, XETRA).isEmpty());
        }
    }

    @Test void onePlanIsEnoughToLookAt() {
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            TradePlan first = plan(levels("100", "95", "110")), second = plan(levels("90", "80", "120"));
            assertEquals("Plan: Einstieg @ 90", drawn(SHARE, XETRA).getFirst(), "the newest one");
            lines.working(first.id());
            assertEquals(List.of("Plan: Einstieg @ 100", "Plan: Stopp @ 95", "Plan: Ziel @ 110"), drawn(SHARE, XETRA));
            // One that watches is worth seeing, too; now the lines say which plan they belong to.
            alarms.set(second, SHARE, XETRA, n("103"));
            assertEquals(6, drawn(SHARE, XETRA).size());
            assertTrue(drawn(SHARE, XETRA).contains("Plan vom 2. März: Stopp mit Alarm @ 80"), drawn(SHARE, XETRA).toString());
            // Time is up: the lines go, unless somebody still waits for the stop.
            plans.revise(first.id(), PlanChange.state(ThesisState.EXPIRED), "Zeit abgelaufen");
            plans.revise(second.id(), PlanChange.state(ThesisState.EXPIRED), "Zeit abgelaufen");
            assertEquals(List.of("Plan: Einstieg @ 90", "Plan: Stopp mit Alarm @ 80", "Plan: Ziel mit Alarm @ 120"), drawn(SHARE, XETRA));
        }
    }

    @Test void anotherCurrencyIsConvertedOrLeftOut() {
        plan(levels("100", "95", "110"));
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            assertTrue(charts.lines(SHARE, NEW_YORK).isEmpty(), "without a rate the lines would stand at wrong prices");
        }
        try (PlanPriceLines lines = lines(dollars())) {
            assertEquals(List.of("Plan: Einstieg 100,00 € @ 125.00", "Plan: Stopp 95,00 € @ 118.75", "Plan: Ziel 110,00 € @ 137.50"), drawn(SHARE, NEW_YORK));
            assertTrue(charts.lines(SHARE, NEW_YORK).stream().noneMatch(shown -> shown.line().movable()));
        }
    }

    @Test void aDraggedLineChangesThePlanAndItsPieces() {
        TradePlan plan = plan(levels("100", "95", "110"));
        alarms.set(plan, SHARE, XETRA, n("103"));
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            drag(Kind.STOP, "97.50");
            TradePlan moved = plans.plan(plan.id()).orElseThrow();
            assertEquals("Stopp 95 → 97,50, Stückzahl 20 → 40", moved.current().reason());
            assertEquals(n("40"), moved.current().levels().orElseThrow().quantity());
            assertEquals(n("97.50"), condition(plan, "stop").price(), "the alarm went along");
            assertEquals("Plan: Stopp mit Alarm", line(Kind.STOP).label());
            assertEquals(LAST_DAY, moved.current().thesis().deadline());
            // The target is part of the forecast, so that goes along as well.
            drag(Kind.TARGET, "120");
            assertEquals(n("120"), plans.plan(plan.id()).orElseThrow().current().thesis().targetPrice());

            calculable = false;
            drag(Kind.STOP, "96");
            assertNull(plans.plan(plan.id()).orElseThrow().current().levels().orElseThrow().quantity(), "the old number would risk more than is allowed");
            assertTrue(problems.isEmpty(), problems.toString());
        }
    }

    @Test void piecesTheUserNamedStay() {
        PlanLevels own = new PlanLevels(n("100"), n("95"), n("110"), "EUR", "XETRA", null, n("7"));
        TradePlan plan = plan(own);
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            drag(Kind.ENTRY, "101");
            assertEquals(own.withEntry(n("101")), plans.plan(plan.id()).orElseThrow().current().levels().orElseThrow());
        }
    }

    @Test void aPriceThatMakesNoSenseIsRefusedAndTheLineGoesBack() {
        TradePlan plan = plan(levels("100", "95", "110"));
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            drag(Kind.STOP, "101");
            assertEquals(List.of("Der Stopp muss unter dem Einstieg liegen."), problems);
            assertEquals(n("95"), line(Kind.STOP).price());
            assertEquals(1, plans.plan(plan.id()).orElseThrow().versions().size());
        }
    }

    @Test void theChartOfTheWarrantSaysWhatItIsWorthThere() {
        plan(levels("100", "95", "110"), InstrumentRef.of(WARRANT));
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            charts.lines(WARRANT, STUTTGART);
            assertEquals(List.of("Plan: Einstieg bei 100,00 € @ 2.00", "Plan: Stopp bei 95,00 € @ 1.50", "Plan: Ziel bei 110,00 € @ 3.00"), drawn(WARRANT, STUTTGART));
            // The chart of the share carries over stops and alarms of its products; these are the plan's own prices again.
            assertTrue(charts.lines(WARRANT, STUTTGART).stream().allMatch(shown -> shown.line().kind() == Kind.IDEA && !shown.line().movable()));
        }
        calculable = false;
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            assertTrue(drawn(WARRANT, STUTTGART).isEmpty());
        }
    }

    @Test void plansOnFallingPricesStayOutOfTheCharts() {
        plans.open(InstrumentRef.of(SHARE), thesis(LAST_DAY, Direction.SHORT), TradePlan.OpenedFrom.CHART, PlanChange.levels(levels("100", "95", "110")));
        try (PlanPriceLines lines = lines(CurrencyRates.none())) {
            assertTrue(charts.lines(SHARE, XETRA).isEmpty());
        }
    }
}
