package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.application.events.UpcomingEvent;
import com.aresstack.aitrader.application.product.ProductReminders;
import com.aresstack.aitrader.application.trading.position.PositionNote.Step;
import com.aresstack.aitrader.application.trading.position.PositionNote.Topic;
import com.aresstack.aitrader.application.trading.position.PositionNote.Urgency;
import com.aresstack.aitrader.application.trading.position.PositionRange.Mark;
import com.aresstack.aitrader.application.trading.position.PositionRange.Origin;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.product.ProductSituation;
import com.aresstack.aitrader.domain.product.SimpleProducts;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.ExitSignal;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingMode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

import static com.aresstack.aitrader.domain.product.SimpleProducts.SHARE;
import static com.aresstack.aitrader.domain.product.SimpleProducts.TODAY;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What is said about a position, and what is offered: a share at 100 euros, or a warrant on it. */
class PositionRulesTest {
    private ProductSituation product;
    private Mark stop, target;
    private boolean rising = true;
    private TradePlan plan;
    private final List<PositionRules.PlanExit> exits = new ArrayList<>();
    private LocalDate leave;
    private PositionAdvice advice;
    private BigDecimal now = n("100"), advised;
    private UpcomingEvent report;
    private String pieces = "20", free, price = "100", orderStop, orderTarget;

    private static BigDecimal n(String value) {
        return value == null ? null : new BigDecimal(value);
    }

    private static Mark mark(String price, Origin origin) {
        return new Mark(n(price), origin);
    }

    private List<PositionNote> notes() {
        OwnPosition position = new OwnPosition(null, "", product == null ? SHARE : SimpleProducts.PRODUCT, null, n(pieces), n(free), n("90"), "EUR", null, n(price), n(price), null, null,
                n(orderStop), n(orderTarget), null);
        PositionRange range = new PositionRange(stop, now, target, n("90"), "EUR", rising, product != null);
        return PositionRules.notes(new PositionRules.Facts(position, product == null ? ProductLink.itself(SHARE) : product.link(), product, range, plan, exits, leave,
                advice, advised, report, ProductReminders.USUAL, TODAY));
    }

    private PositionNote first() {
        return notes().getFirst();
    }

    private void says(String title, String text, Step step) {
        assertEquals(title + ": " + text, first().title() + ": " + first().text());
        assertEquals(step, first().step());
    }

    private static Optional<PositionNote> about(List<PositionNote> notes, Topic topic) {
        return notes.stream().filter(note -> note.topic() == topic).findFirst();
    }

    private void advises(PositionAdvice.Action action, String sentence) {
        IdeaSecurity share = new IdeaSecurity("", "DEMO-A", "", "Demo Industrie AG", "EUR", "", "");
        advice = new PositionAdvice(new HeldPosition(share, "", n(pieces), null, null, null, null, false, ""), action, sentence, List.of(), List.of(), advised, now, TODAY, List.of());
    }

    private void planned(ThesisState state) {
        Thesis thesis = new Thesis("Erholung", null, Instant.EPOCH, "", "", "", "", List.of(), Direction.LONG, null, null, null, "", 0, Thesis.Origin.MANUAL);
        plan = new TradePlan(new PlanId("demo"), Optional.empty(), InstrumentRef.of(SHARE), TradingMode.DEMO, null,
                List.of(new PlanVersion(1, Instant.EPOCH, "", thesis, state, "", null, null, null, null, null, null, "")));
    }

    private void rule(OrderIntent intent, boolean forced, String pieces, String why) {
        exits.add(new PositionRules.PlanExit("Mitwandernder Stopp", new ExitSignal(new PlanId("demo"), null, "e4", intent, n(pieces), Instant.EPOCH, forced, List.of(why), null)));
    }

    // ── Stop and target ─────────────────────────────────────────

    @Test void betweenStopAndTargetThereIsNothingToDo() {
        stop = mark("95", Origin.ALARM);
        target = mark("110", Origin.ALARM);
        says("Läuft", "Noch 10 % bis zum Ziel, 5,0 % bis zum Stopp.", Step.NONE);
        assertEquals(Urgency.CALM, first().urgency());
        planned(ThesisState.ACTIVE);
        says("Läuft nach Plan", "Noch 10 % bis zum Ziel, 5,0 % bis zum Stopp.", Step.NONE);
        target = null;
        says("Läuft nach Plan", "Noch 5,0 % bis zum Stopp.", Step.NONE);
        assertEquals(1, notes().size());
    }

    @Test void belowTheStopItHasToBeSold() {
        stop = mark("103", Origin.PLAN);
        says("Stopp unterschritten", "Die Aktie steht bei 100,00 €, dein Stopp liegt bei 103,00 €.", Step.SELL);
        assertEquals(Urgency.ACT, first().urgency());
        stop = mark("100", Origin.PLAN);
        assertEquals("Stopp erreicht", first().title());
    }

    @Test void aProductOnFallingPricesHasItsStopAbove() {
        product = SimpleProducts.situation(SimpleProducts.terms(ProductType.CLASSIC_PUT, "100", null, null, 200), 200, SimpleProducts.pieces(20, "0.40"));
        rising = false;
        stop = mark("97", Origin.PLAN);
        target = mark("80", Origin.PLAN);
        says("Stopp überschritten", "Die Aktie steht bei 100,00 €, dein Stopp liegt bei 97,00 €.", Step.SELL);
        stop = mark("104", Origin.PLAN);
        says("Läuft", "Noch 20 % bis zum Ziel, 4,0 % bis zum Stopp.", Step.NONE);
    }

    @Test void anOrderAtTheStopDoesTheWorkItself() {
        stop = mark("100.5", Origin.ORDER);
        orderStop = "99";
        assertEquals(Topic.RUNNING, first().topic(), "worked out for the share it looks reached, but the order says no");
        orderStop = "100";
        says("Stopp erreicht", "Deine Verkaufsorder mit dem Stopp müsste jetzt ausgeführt werden.", Step.ORDERS);
        assertEquals(Urgency.LOOK, first().urgency());
        stop = null;
        orderStop = null;
        target = mark("100", Origin.ORDER);
        orderTarget = "99.5";
        assertEquals("Ziel erreicht", first().title());
        assertEquals(Step.ORDERS, first().step());
    }

    @Test void theTargetIsADecision() {
        stop = mark("95", Origin.PLAN);
        target = mark("99.6", Origin.PLAN);
        says("Ziel erreicht", "Die Aktie steht bei 100,00 €, dein Ziel war 99,60 €. Verkaufen, oder den Stopp nachziehen und weiterlaufen lassen.", Step.SELL);
    }

    @Test void closeToTheStopIsWorthALook() {
        stop = mark("98.8", Origin.ALARM);
        says("Kurz vor dem Stopp", "Noch 1,2 % bis zu deinem Stopp bei 98,80 €.", Step.CHART);
        stop = new Mark(n("98.8"), Origin.ALARM, n("100"));
        assertEquals("Läuft", first().title(), "a moment ago the user wanted it that close");
        now = n("99.3");
        assertEquals("Kurz vor dem Stopp", first().title());
        stop = new Mark(n("98.8"), Origin.ALARM, n("108"));
        now = n("100");
        assertEquals("Kurz vor dem Stopp", first().title(), "most of its way is gone");
    }

    @Test void withoutAStopOneIsOffered() {
        says("Läuft", "Kein Stopp gesetzt.", Step.NONE);
        assertEquals(Step.STOP, notes().get(1).step());
        assertNull(notes().get(1).price(), "the course has to suggest one");
        advised = n("94.2");
        advises(PositionAdvice.Action.TRAIL_STOP, "Hier ist kein Stopp bekannt. Sinnvoll sind 94,20 €.");
        PositionNote hint = notes().get(1);
        assertEquals(Topic.NO_STOP, hint.topic());
        assertEquals("Hier ist kein Stopp bekannt. Sinnvoll sind 94,20 €.", hint.text());
        assertEquals("Stopp setzen", hint.action());
        assertEquals(n("94.2"), hint.price());
        advised = n("101");
        assertNull(notes().get(1).price(), "a stop above the price would sell at once");
        now = null;
        assertEquals(List.of("Läuft"), notes().stream().map(PositionNote::title).toList(), "without a price there is nothing to hold a stop against");
    }

    @Test void theStopMovesAlongWhenItIsWorthIt() {
        stop = mark("90", Origin.PLAN);
        advised = n("94.2");
        PositionNote trail = about(notes(), Topic.TRAIL).orElseThrow();
        assertEquals("Dein Stopp kann von 90,00 € auf 94,20 € mit.", trail.text());
        assertEquals("Stopp nachziehen", trail.action());
        assertEquals("Läuft", first().title(), "nobody has to do that");
        stop = new Mark(n("90"), Origin.ALARM, n("99.8"));
        assertTrue(about(notes(), Topic.TRAIL).isEmpty(), "the user has set it here a moment ago");
        stop = new Mark(n("90"), Origin.ALARM, n("97"));
        assertTrue(about(notes(), Topic.TRAIL).isPresent(), "the price has gone on since");
        advised = n("90.3");
        assertTrue(about(notes(), Topic.TRAIL).isEmpty());
        advised = n("85");
        assertTrue(about(notes(), Topic.TRAIL).isEmpty(), "never back");
    }

    // ── The plan ────────────────────────────────────────────────

    @Test void whatThePlanWantedIsSaid() {
        planned(ThesisState.REFUTED);
        says("Idee widerlegt", "Du hast den Grund für diesen Kauf für widerlegt erklärt, hältst die Position aber noch.", Step.SELL);
        planned(ThesisState.EXPIRED);
        leave = TODAY.minusDays(1);
        says("Geplante Zeit ist um", "Laut Handelsplan wolltest du spätestens am 1. März verkauft haben. Verkaufen, oder den Plan bewusst verlängern.", Step.SELL);
        leave = TODAY;
        says("Letzter geplanter Tag", "Laut Handelsplan willst du heute verkaufen.", Step.SELL);
        assertEquals(Urgency.LOOK, first().urgency(), "the last day belongs to the plan");
        leave = TODAY.plusDays(1);
        assertEquals(Topic.RUNNING, first().topic());
    }

    @Test void theExitRulesOfThePlanSpeakByTheirNames() {
        planned(ThesisState.ACTIVE);
        rule(OrderIntent.RISK_EXIT, true, null, "Der Schluss liegt unter 97,20.");
        says("Dein Plan sagt: verkaufen", "„Mitwandernder Stopp“: Der Schluss liegt unter 97,20.", Step.SELL);
        exits.clear();
        rule(OrderIntent.PATTERN_EXIT, false, null, "Zwei gleich hohe Hochs.");
        says("Warnung aus deinem Plan", "„Mitwandernder Stopp“: Zwei gleich hohe Hochs.", Step.CHART);
        exits.clear();
        rule(OrderIntent.PARTIAL_PROFIT, true, "8", "Das erste Ziel ist erreicht.");
        assertEquals(Step.SELL_PART, first().step());
        assertEquals(n("8"), first().pieces());
        exits.clear();
        rule(OrderIntent.THESIS_EXIT, true, null, "Die Frist ist abgelaufen.");
        assertEquals(Topic.RUNNING, first().topic(), "the last day is told in other words");
    }

    // ── Warrants ────────────────────────────────────────────────

    private void call(int days) {
        product = SimpleProducts.situation(SimpleProducts.terms(ProductType.CLASSIC_CALL, "100", null, null, days), days, SimpleProducts.pieces(20, "0.40"));
    }

    @Test void theLastDaysOfAWarrantAreCounted() {
        stop = mark("90", Origin.ALARM);
        call(9);
        assertEquals("Verfall in neun Tagen", first().title());
        assertEquals(Urgency.LOOK, first().urgency());
        assertEquals("Nachfolger", first().action());
        call(3);
        assertEquals(Urgency.ACT, first().urgency());
        assertEquals("Verfall in drei Tagen", first().title());
        call(1);
        assertEquals("Verfall morgen", first().title());
        call(0);
        assertEquals("Verfall heute", first().title());
        call(23);
        assertEquals("Läuft", first().title(), "that is early enough to stay in the second row");
        assertEquals("Verfall in 23 Tagen", notes().get(1).title());
        call(45);
        assertTrue(about(notes(), Topic.EXPIRY).isEmpty());
        advises(PositionAdvice.Action.SWITCH, "Ein länger laufender hält mehr aus.");
        says("Schein wechseln", "Ein länger laufender hält mehr aus.", Step.SUCCESSOR);
    }

    @Test void aWarrantThatIsOverNeedsNoFurtherWords() {
        product = SimpleProducts.situation(SimpleProducts.terms(ProductType.CLASSIC_CALL, "100", null, null, -2), null, SimpleProducts.pieces(20, "0.40"));
        stop = mark("110", Origin.PLAN);
        assertEquals(List.of("Abgelaufen"), notes().stream().map(PositionNote::title).toList());
        product = SimpleProducts.situation(SimpleProducts.terms(ProductType.TURBO_LONG, "90", null, "101", null), null, SimpleProducts.pieces(20, "0.40"));
        assertEquals(List.of("Ausgeknockt"), notes().stream().map(PositionNote::title).toList());
        assertEquals("Die Aktie hat die Barriere bei 101,00 € erreicht, der Schein ist verfallen.", first().text());
    }

    @Test void aBarrierCloseByCannotWait() {
        product = SimpleProducts.situation(SimpleProducts.terms(ProductType.TURBO_LONG, "97", null, "97", null), null, SimpleProducts.pieces(20, "0.40"));
        says("Nur noch 3,0 % bis zum Knock-out", "Fällt die Aktie um 3 % auf 97,00 €, ist der Schein wertlos.", Step.SELL);
        assertEquals(Urgency.ACT, first().urgency());
        product = SimpleProducts.situation(SimpleProducts.terms(ProductType.TURBO_LONG, "90", null, "90", null), null, SimpleProducts.pieces(20, "0.40"));
        assertTrue(about(notes(), Topic.KNOCK_OUT).isEmpty());
    }

    @Test void timeValueThatMeltsIsWorthALook() {
        stop = mark("90", Origin.ALARM);
        call(60);
        assertEquals("Zeitwert schmilzt", first().title());
        assertTrue(first().text().contains("Jeder Tag ohne Bewegung kostet dich"), first().text());
        call(300);
        assertEquals("Läuft", first().title());
    }

    // ── What others say ─────────────────────────────────────────

    @Test void anAdviceToSellIsNotSaidTwice() {
        stop = mark("90", Origin.PLAN);
        advises(PositionAdvice.Action.EXIT, "Die Aktie fällt seit Monaten.");
        says("Aussteigen", "Die Aktie fällt seit Monaten.", Step.SELL);
        assertEquals(Urgency.LOOK, first().urgency());
        stop = mark("103", Origin.PLAN);
        assertEquals(List.of("Stopp unterschritten", "Läuft"), notes().stream().map(PositionNote::title).toList());
    }

    @Test void withEveryPieceInAWaitingSaleThatOrderComesFirst() {
        stop = mark("90", Origin.ORDER);
        free = "0";
        advises(PositionAdvice.Action.EXIT, "Die Aktie fällt seit Monaten.");
        says("Aussteigen", "Die Aktie fällt seit Monaten.", Step.ORDERS);
        assertEquals("Order ansehen", first().action());
        advises(PositionAdvice.Action.TAKE_PARTIAL, "Es lohnt sich, einen Teil zu sichern.");
        assertEquals(Step.ORDERS, first().step());
        free = "5";
        assertEquals(Step.SELL_PART, first().step());
        assertEquals(n("2"), first().pieces(), "of what is free");
    }

    @Test void halfOfItCanBeSold() {
        stop = mark("90", Origin.PLAN);
        pieces = "15";
        advises(PositionAdvice.Action.TAKE_PARTIAL, "Es lohnt sich, einen Teil zu sichern.");
        says("Teilgewinn mitnehmen", "Es lohnt sich, einen Teil zu sichern.", Step.SELL_PART);
        assertEquals(n("7"), first().pieces());
        pieces = "1";
        assertEquals(Step.SELL, first().step(), "a single piece has no half");
    }

    @Test void quarterlyFiguresCloseByAreNamed() {
        stop = mark("90", Origin.PLAN);
        report = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(3), null, false, "Quartalszahlen", "Üblich sind danach ±6 %.", OptionalDouble.of(6), null);
        says("Quartalszahlen in drei Tagen", "Üblich sind danach ±6 %.", Step.EVENT);
        report = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(1), null, false, "Quartalszahlen", "Quartalszahlen morgen vor Börsenbeginn (bis 9:00 Uhr). Üblich sind danach ±2,1 %.",
                OptionalDouble.of(2.1), null);
        says("Quartalszahlen morgen", "Vor Börsenbeginn (bis 9:00 Uhr). Üblich sind danach ±2,1 %.", Step.EVENT);
        report = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY, null, false, "Quartalszahlen", "Quartalszahlen heute.", null, null);
        says("Quartalszahlen heute", "", Step.EVENT);
        report = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(4), null, false, "Quartalszahlen", "", null, null);
        assertEquals("Läuft", first().title());
    }

    @Test void quarterlyFiguresCanCostAWarrantItsTimeValue() {
        stop = mark("90", Origin.PLAN);
        call(30);
        report = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(3), null, false, "Quartalszahlen", "Üblich sind danach ±6 %.", OptionalDouble.of(6), null);
        says("Quartalszahlen in drei Tagen", "Üblich sind danach ±6 %. Erst wenn die Aktie danach um etwa 0,5 % steigt, ist der Schein mehr wert als jetzt.", Step.EVENT);
    }

    @Test void withoutAPriceNothingIsGuessed() {
        now = null;
        price = null;
        stop = mark("90", Origin.PLAN);
        says("Kein Kurs", "Für diesen Wert kommt gerade kein Kurs.", Step.NONE);
    }

    @Test void theMostPressingComesFirst() {
        call(9);
        stop = mark("103", Origin.PLAN);
        report = new UpcomingEvent(UpcomingEvent.Type.REPORT, TODAY.plusDays(1), null, false, "Quartalszahlen", "", null, null);
        assertEquals(List.of("Stopp unterschritten", "Verfall in neun Tagen", "Quartalszahlen morgen", "Läuft"), notes().stream().map(PositionNote::title).toList());
    }

    @Test void aPracticePositionHasItsOwnKey() {
        OwnPosition practised = new OwnPosition(new AccountId("UEBUNG-1"), "Übungskonto", SHARE, null, BigDecimal.TEN, BigDecimal.ONE, null, "EUR", null, null, null, null, null, null, null, null);
        assertEquals("UEBUNG-1:DEMO-A", practised.key());
        assertEquals(BigDecimal.ONE, practised.sellable());
    }
}
