package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.position.PositionRange.Origin;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.SimpleProducts;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static com.aresstack.aitrader.domain.product.SimpleProducts.PRODUCT;
import static com.aresstack.aitrader.domain.product.SimpleProducts.SHARE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Where stop and target of a position come from: the plan, waiting orders and alarms, on a share or on a warrant. */
class PositionMarksTest {
    private static final Instant NOW = Instant.parse("2026-03-02T09:00:00Z");
    private static final Listing XETRA = venue(SHARE, "XETRA", "EUR"), NEW_YORK = venue(SHARE, "NYS", "USD"), STUTTGART = venue(PRODUCT, "STU", "EUR");
    private static final AccountId PRACTICE = new AccountId("UEBUNG-1");
    /** One euro costs 1.25 dollars. */
    private static final CurrencyRates RATES = new CurrencyRates() {
        @Override public Optional<ExchangeRate> rate(String from, String to) {
            String value = from.equals(to) ? "1" : (from + to).equals("EURUSD") ? "1.25" : (from + to).equals("USDEUR") ? "0.8" : null;
            return value == null ? Optional.empty() : Optional.of(new ExchangeRate(from, to, new BigDecimal(value), ExchangeRate.Kind.QUOTED, null, NOW, "Test", DataQuality.LIVE));
        }
        @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
        @Override public String missing(String from, String to) { return ""; }
        @Override public Subscription onChange(Runnable listener) { return () -> { }; }
    };

    private final List<Alert> alerts = new ArrayList<>();
    private final PositionMarks marks = new PositionMarks(RATES);
    private int ids;

    private static Listing venue(Instrument instrument, String exchange, String currency) {
        return new Listing(new ListingId(instrument.id() + "." + exchange), instrument.id(), exchange, exchange, currency, BigDecimal.ONE);
    }

    private static BigDecimal n(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static OwnPosition held(AccountId practice, Instrument instrument, Listing listing, String cost, String price, String stop, String target) {
        return new OwnPosition(practice, "", instrument, listing, n("10"), null, n(cost), "EUR", listing.currency().equals("EUR") ? n(cost) : null, n(price), null, null, null, n(stop), n(target), null);
    }

    private static OwnPosition share(String price) {
        return held(null, SHARE, XETRA, "90", price, null, null);
    }

    private static TradePlan plan(String id, InstrumentRef product, PlanLevels levels, ThesisState state, Instant at) {
        Thesis thesis = new Thesis("Erholung", null, NOW, "", "", "", "", List.of(), Direction.LONG, null, null, null, "", 0, Thesis.Origin.MANUAL);
        return new TradePlan(new PlanId(id), Optional.empty(), InstrumentRef.of(SHARE), TradingMode.DEMO, null,
                List.of(new PlanVersion(1, at, "", thesis, state, "", Optional.ofNullable(product), null, null, null, null, null, "", Optional.ofNullable(levels))));
    }

    private static PlanLevels levels(String entry, String stop, String target, String currency) {
        return new PlanLevels(n(entry), n(stop), n(target), currency, "", null, n("10"));
    }

    private void alarm(Listing listing, String key, PriceCondition condition, boolean on, boolean fired) {
        Instrument about = listing == STUTTGART ? PRODUCT : SHARE;
        alerts.add(new Alert("a" + ++ids, about, listing, condition, "", "", key, false, null, on, false, NOW, null, AlertMemory.EMPTY, NOW,
                fired ? new AlertHit(NOW, condition.price(), "", "", "", false, false) : null));
    }

    private PositionRange range(OwnPosition position, ProductSituation product, TradePlan plan) {
        return marks.range(position, product, plan, alerts, NOW);
    }

    private static ProductSituation warrant(ProductType type) {
        return SimpleProducts.situation(SimpleProducts.terms(type, "100", null, null, 100), 100, SimpleProducts.pieces(10, "0.40"));
    }

    // ── A share ─────────────────────────────────────────────────

    @Test void thePlanSaysWhereItEnds() {
        PositionRange range = range(share("100"), null, plan("p", null, levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW));
        assertEquals(new PositionRange.Mark(n("95"), Origin.PLAN, n("98")), range.stop());
        assertEquals(new PositionRange.Mark(n("110"), Origin.PLAN, n("98")), range.target());
        assertEquals(n("90"), range.entry(), "what it really cost");
        assertEquals(5, range.toStop().orElseThrow(), 1e-9);
        assertEquals(10, range.toTarget().orElseThrow(), 1e-9);
        assertFalse(range.stopped() || range.reached());
        assertTrue(range(share("94"), null, plan("p", null, levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW)).stopped());
        assertTrue(range(share("110"), null, plan("p", null, levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW)).reached());
    }

    @Test void whatThePriceComesToFirstCounts() {
        alarm(XETRA, "position:depot:DEMO-A:stop", PriceCondition.below(n("97")), true, false);
        alarm(XETRA, "position:depot:DEMO-A:target", PriceCondition.above(n("115")), true, false);
        PositionRange range = range(held(null, SHARE, XETRA, "90", "100", "96", "120"), null, plan("p", null, levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW));
        assertEquals(new PositionRange.Mark(n("97"), Origin.ALARM), range.stop());
        assertEquals(new PositionRange.Mark(n("110"), Origin.PLAN, n("98")), range.target());
        range = range(held(null, SHARE, XETRA, "90", "100", "97", null), null, null);
        assertEquals(Origin.ALARM, range.stop().origin());
        alerts.clear();
        assertEquals(new PositionRange.Mark(n("97"), Origin.ORDER), range(held(null, SHARE, XETRA, "90", "100", "97", null), null, null).stop());
    }

    @Test void anAlarmRemembersWhereThePriceStoodWhenItWasSet() {
        alerts.add(new Alert("a", SHARE, NEW_YORK, PriceCondition.below(n("120")), "", "", "position:depot:DEMO-A:stop", false, null, true, false, NOW, n("125"), AlertMemory.EMPTY, NOW, null));
        assertEquals(new PositionRange.Mark(n("96.00"), Origin.ALARM, n("100.00")), range(share("99"), null, null).stop());
    }

    @Test void aPlanSaysNothingAboutAWarrantOfWhichNobodyKnowsTheShare() {
        TradePlan plan = plan("p", InstrumentRef.of(PRODUCT), levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW);
        PositionRange range = range(held(null, PRODUCT, STUTTGART, "0.40", "0.55", null, null), null, plan);
        assertNull(range.stop(), "95 euros are a price of the share, and the warrant costs 55 cents");
        assertFalse(range.stopped() || range.reached());
        assertEquals("EUR", range.currency());
    }

    @Test void aStopThatHasGoneOffIsStillTheStop() {
        alarm(XETRA, "position:depot:DEMO-A:stop", PriceCondition.below(n("97")), false, true);
        assertTrue(range(share("96"), null, null).stopped());
        alerts.clear();
        alarm(XETRA, "position:depot:DEMO-A:stop", PriceCondition.below(n("97")), false, false);
        assertNull(range(share("96"), null, null).stop(), "the user has switched it off");
    }

    @Test void everyAccountHasItsOwnStops() {
        alarm(XETRA, "position:depot:DEMO-A:stop", PriceCondition.below(n("97")), true, false);
        assertNull(range(held(PRACTICE, SHARE, XETRA, "90", "100", null, null), null, null).stop());
        alarm(XETRA, "position:UEBUNG-1:DEMO-A:stop", PriceCondition.below(n("93")), true, false);
        assertEquals(n("93"), range(held(PRACTICE, SHARE, XETRA, "90", "100", null, null), null, null).stop().price());
        assertEquals(n("97"), range(share("100"), null, null).stop().price());
    }

    @Test void anAlarmBelowThePriceIsAStopWhileThereIsNoOther() {
        alarm(XETRA, "", PriceCondition.below(n("92")), true, false);
        alarm(XETRA, "", PriceCondition.above(n("104")), true, false);
        alarm(XETRA, "plan:x:entry", PriceCondition.below(n("99")), true, false);
        PositionRange range = range(share("100"), null, null);
        assertEquals(new PositionRange.Mark(n("92"), Origin.ALARM), range.stop());
        assertNull(range.target(), "above the price it may mean anything");
        assertEquals(n("88"), range(share("100"), null, plan("p", null, levels("98", "88", "110", "EUR"), ThesisState.ACTIVE, NOW)).stop().price());
        assertNull(range(share("91"), null, null).stop(), "below the alarm it says nothing any more");
    }

    @Test void theStopOfAnIdeaCounts() {
        alarm(XETRA, "idee:position:DEMO-A", PriceCondition.below(n("92")), true, false);
        assertEquals(n("92"), range(share("91"), null, null).stop().price());
        assertTrue(range(share("91"), null, null).stopped());
    }

    @Test void pricesInDollarsAreConverted() {
        alarm(NEW_YORK, "position:depot:DEMO-A:stop", PriceCondition.below(n("118.75")), true, false);
        assertEquals(0, n("95").compareTo(range(share("100"), null, null).stop().price()));
        PositionRange range = range(share("100"), null, plan("p", null, levels("120", "110", "150", "USD"), ThesisState.ACTIVE, NOW));
        assertEquals("USD", range.currency(), "as in the plan");
        assertEquals(0, n("125").compareTo(range.now()));
        assertEquals(0, n("118.75").compareTo(range.stop().price()));
        assertEquals(20, range.toTarget().orElseThrow(), 1e-9);
    }

    @Test void withoutARateNothingIsClaimed() {
        alarm(venue(SHARE, "LSE", "GBP"), "position:depot:DEMO-A:stop", PriceCondition.below(n("97")), true, false);
        assertNull(range(share("100"), null, null).stop());
    }

    // ── A warrant ───────────────────────────────────────────────

    @Test void aWarrantIsLookedAtByItsShare() {
        OwnPosition position = held(null, PRODUCT, STUTTGART, "0.40", "0.49", null, null);
        TradePlan plan = plan("p", InstrumentRef.of(PRODUCT), levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW);
        PositionRange range = range(position, warrant(ProductType.CLASSIC_CALL), plan);
        assertTrue(range.underlying());
        assertEquals(n("100"), range.now());
        assertEquals(n("95"), range.stop().price());
        assertEquals(n("98"), range.entry(), "the price of the share at the purchase is only in the plan");
    }

    @Test void anOrderOnTheWarrantMeansAPriceOfTheShare() {
        OwnPosition position = held(null, PRODUCT, STUTTGART, "0.40", "0.49", null, "1.49");
        PositionRange range = range(position, warrant(ProductType.CLASSIC_CALL), null);
        assertEquals(110, range.target().price().doubleValue(), 0.05);
        assertEquals(Origin.ORDER, range.target().origin());
        assertNull(range.entry());
        alarm(STUTTGART, "", PriceCondition.above(n("0.99")), true, false);
        assertEquals(110, range(position, warrant(ProductType.CLASSIC_CALL), null).target().price().doubleValue(), 0.05, "a loose alarm is no target");
    }

    @Test void aPutHasItsStopAbove() {
        alarm(XETRA, "", PriceCondition.above(n("106")), true, false);
        alarm(XETRA, "", PriceCondition.below(n("92")), true, false);
        PositionRange range = range(held(null, PRODUCT, STUTTGART, "0.40", "0.49", null, null), warrant(ProductType.CLASSIC_PUT), null);
        assertFalse(range.rising());
        assertEquals(n("106"), range.stop().price());
        assertEquals(6, range.toStop().orElseThrow(), 1e-9);
    }

    @Test void withoutThePriceOfTheShareItsOwnPriceDecides() {
        ProductSituation known = warrant(ProductType.CLASSIC_PUT);
        ProductSituation blind = new ProductSituation(known.link(), null, ProductSituation.Prices.NONE, null, "Kein Kurs.", SimpleProducts.TODAY);
        PositionRange range = range(held(null, PRODUCT, STUTTGART, "0.40", "0.49", "0.35", "0.80"), blind, plan("p", InstrumentRef.of(PRODUCT), levels("98", "95", "110", "EUR"), ThesisState.ACTIVE, NOW));
        assertFalse(range.underlying());
        assertTrue(range.rising(), "whatever it was bought for, its own price has to rise");
        assertEquals(n("0.35"), range.stop().price());
        assertEquals(n("0.80"), range.target().price());
        assertEquals(n("0.40"), range.entry());
    }

    // ── Which plan ──────────────────────────────────────────────

    @Test void thePlanOfWhatIsHeldIsFound() {
        InstrumentRef share = InstrumentRef.of(SHARE), warrant = InstrumentRef.of(PRODUCT);
        TradePlan open = plan("open", null, null, ThesisState.ACTIVE, NOW), first = plan("first", warrant, null, ThesisState.ACTIVE, NOW),
                newer = plan("newer", warrant, null, ThesisState.ACTIVE, NOW.plusSeconds(60)), refuted = plan("refuted", warrant, null, ThesisState.REFUTED, NOW.plusSeconds(90)),
                closed = plan("closed", warrant, null, ThesisState.CLOSED, NOW.plusSeconds(120));
        assertEquals(Optional.of(newer), PositionMarks.plan(List.of(open, first, newer, refuted, closed), warrant, share));
        assertEquals(Optional.of(refuted), PositionMarks.plan(List.of(refuted, closed), warrant, share));
        assertEquals(Optional.empty(), PositionMarks.plan(List.of(closed), warrant, share));
        assertEquals(Optional.of(open), PositionMarks.plan(List.of(open), warrant, share), "nothing had been chosen when it was written");
        assertEquals(Optional.of(open), PositionMarks.plan(List.of(first, open), share, share));
        assertEquals(Optional.empty(), PositionMarks.plan(List.of(first), share, share), "that one was about a warrant");
    }
}
