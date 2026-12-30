package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.AnalystCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ExtremeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.InsiderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.KnockOutCondition;
import com.aresstack.aitrader.domain.alerts.conditions.NewsCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TrailingCondition;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static com.aresstack.aitrader.application.alerts.Bench.DEMO;
import static com.aresstack.aitrader.application.alerts.Bench.OTHER;
import static com.aresstack.aitrader.application.alerts.Bench.OTHER_VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.VENUE;
import static com.aresstack.aitrader.application.alerts.Bench.of;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertDeskTest {
    private final Bench bench = new Bench();

    @Test
    void goesOffOnceWhenThePriceFallsBelowTheMark() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(203);
        bench.price(200.5);
        assertTrue(bench.hits.isEmpty());
        bench.price(199.8);
        assertEquals(List.of("Demo Industrie AG unter 200,00 €"), bench.told());
        Alert told = bench.hits.getFirst().getFirst();
        assertEquals(alert.id(), told.id());
        assertEquals("ist unter 200,00 € gefallen", told.last().sentence());
        assertEquals(0, of(199.8).compareTo(told.last().price()));
        assertFalse(told.last().missed());
        bench.price(203);
        bench.price(198);
        assertEquals(1, bench.hits.size(), "an alarm for once is done with that");
        assertEquals(AlertView.State.FRESH, desk.views().getFirst().state());
        desk.seen(alert.id());
        assertEquals(AlertView.State.DONE, desk.views().getFirst().state());
    }

    @Test
    void aPriceThatJumpsOverTheMarkGoesOffToo() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.of(DEMO, VENUE, new PriceCondition(PriceCondition.Side.REACHED, of(200), false)));
        bench.price(210);
        bench.price(190);
        assertEquals(List.of("Demo Industrie AG unter 200,00 €"), bench.told());
    }

    @Test
    void aPriceAlreadyBeyondTheMarkHasToComeBackFirst() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(195);
        bench.price(194);
        assertTrue(bench.hits.isEmpty());
        bench.price(201);
        bench.price(199);
        assertEquals(1, bench.hits.size());
    }

    @Test
    void anAlarmWhoseVenueIsFoundLaterBeginsWithThePriceKnownThere() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(150)));
        bench.price(205);
        Alert alert = desk.add(AlertRequest.below(DEMO, null, of(200)));
        assertEquals(0, of(205).compareTo(desk.find(alert.id()).orElseThrow().createdPrice()));
        bench.price(198);
        assertEquals(List.of("Demo Industrie AG unter 200,00 €"), bench.told(), "the very next price may already be beyond the mark");
    }

    /** Fetching the candles takes a moment, and the price does not wait for them. */
    @Test
    void whatHappensBeforeTheCandlesHaveComeStillCounts() {
        bench.market.candles(AggregationPeriod.ONE_DAY, "2027-03-08T00:00", new double[] {100, 110, 95, 100}, new double[] {100, 105, 95, 100});
        bench.market.historyDead = true;
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.of(DEMO, VENUE, new ExtremeCondition(true)));
        bench.price(100);
        bench.price(120);
        assertEquals("Kursverlauf fehlt", desk.view(alert.id()).orElseThrow().waiting());
        bench.market.historyDead = false;
        bench.pass(Duration.ofMinutes(1));
        assertEquals(List.of("Demo Industrie AG neues 52-Wochen-Hoch"), bench.told());
    }

    @Test
    void whatWasThereWhenTheAlarmWasSetIsNoNewsHoweverLateTheCandlesCome() {
        bench.market.candles(AggregationPeriod.ONE_DAY, "2027-03-08T00:00", new double[] {100, 110, 95, 100}, new double[] {100, 105, 95, 100});
        bench.market.historyDead = true;
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.of(DEMO, VENUE, new ExtremeCondition(true)));
        bench.price(115);
        bench.price(120);
        bench.market.historyDead = false;
        bench.pass(Duration.ofMinutes(1));
        assertEquals(List.of(), bench.told());
    }

    @Test
    void anAlarmSaysThatItsCandlesAreStillComing() {
        Deque<Runnable> jobs = new ArrayDeque<>();
        AlertDesk desk = new AlertDesk(new AlertKinds(), AlertStore.none(), bench.market, bench.clock, jobs::add);
        desk.start();
        while (!jobs.isEmpty()) jobs.poll().run();
        Alert extreme = desk.add(AlertRequest.of(DEMO, VENUE, new ExtremeCondition(true)));
        Alert change = desk.add(AlertRequest.of(DEMO, VENUE, new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(5))));
        bench.market.candles(AggregationPeriod.ONE_DAY, "2027-03-08T00:00", new double[] {100, 110, 95, 100});
        bench.market.previousClose = of(100);
        jobs.poll().run();
        bench.price(101);
        assertEquals("Kursverlauf wird geladen", desk.view(extreme.id()).orElseThrow().waiting());
        assertEquals("", desk.view(change.id()).orElseThrow().waiting(), "the venue has named yesterday's close");
        while (!jobs.isEmpty()) jobs.poll().run();
        assertEquals("", desk.view(extreme.id()).orElseThrow().waiting());
    }

    @Test
    void anAlarmThatGoesOffAtOnceIsToldAsSetFirst() {
        AlertDesk desk = bench.start();
        List<String> order = new ArrayList<>();
        desk.onAdded(alerts -> order.add("set"));
        desk.onHit(alerts -> order.add("gone off"));
        bench.market.first = new MarketDataSnapshot.Quote(of(205), BigDecimal.TEN, bench.clock.instant());
        KnockOutCondition.Barrier near = new KnockOutCondition.Barrier(VENUE, "Demo Industrie AG", of(190), true);
        desk.add(AlertRequest.of(OTHER, null, new KnockOutCondition(of(10), product -> Optional.of(near))));
        assertEquals(List.of("set", "gone off"), order);
        assertEquals(List.of("Demo Handel AG nur noch 7,3 % bis Knock-out"), bench.told());
    }

    @Test
    void anAlarmForEveryTimeWaitsUntilThePriceHasLeftTheMark() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.above(DEMO, VENUE, of(200)).repeating());
        bench.price(199);
        bench.price(200.1);
        bench.price(199.9);
        bench.price(200.1);
        assertEquals(1, bench.hits.size(), "a price that swings around its mark reports itself once");
        bench.price(199);
        bench.price(201);
        assertEquals(2, bench.hits.size());
        assertTrue(desk.all().getFirst().on());
    }

    @Test
    void alarmsOnOneVenueShareOneSubscription() {
        AlertDesk desk = bench.start();
        List<Alert> both = desk.addAll(List.of(AlertRequest.below(DEMO, VENUE, of(190)), AlertRequest.above(DEMO, VENUE, of(210))));
        desk.add(AlertRequest.above(DEMO, null, of(220)));
        assertEquals(1, bench.market.subscriptions);
        assertEquals(1, bench.market.open.size());
        assertEquals(2, bench.added.getFirst().size(), "several at once are one step");
        desk.add(AlertRequest.above(OTHER, null, of(10)));
        assertEquals(Set.of(VENUE.id().value(), OTHER_VENUE.id().value()), bench.market.open.keySet());
        desk.remove(both.get(0).id());
        desk.remove(both.get(1).id());
        assertEquals(2, bench.market.open.size());
        desk.alerts(DEMO).forEach(alert -> desk.disarm(alert.id()));
        assertEquals(Set.of(OTHER_VENUE.id().value()), bench.market.open.keySet(), "nobody needs its price any more");
    }

    @Test
    void whatHappenedWhileTheProgramWasOffIsMadeUpFor() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)).note("Dann nachkaufen."));
        desk.add(AlertRequest.above(DEMO, VENUE, of(230)));
        bench.price(205);
        bench.pass(Duration.ofMinutes(1));
        desk.close();
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:01", new double[]{205, 206, 204, 205}, new double[]{205, 205, 203, 203},
                new double[]{203, 203, 198, 201}, new double[]{201, 207, 201, 206});
        bench.clock.set("2027-03-10T11:00");
        bench.restart().start();
        assertEquals(1, bench.hits.size());
        Alert told = bench.hits.getFirst().getFirst();
        assertEquals(1, bench.hits.getFirst().size(), "the other mark was not reached");
        assertTrue(told.last().missed());
        assertEquals("unter 200,00 €", told.last().headline());
        assertEquals(0, of(200).compareTo(told.last().price()), "the candle went through the mark, so that is the price it went off at");
        assertEquals("2027-03-10T10:03", told.last().time().atZone(Bench.BERLIN).toLocalDateTime().toString().substring(0, 16));
        assertEquals("Dann nachkaufen.", told.note());
        bench.price(206);
        bench.price(229);
        assertEquals(1, bench.hits.size());
        bench.price(231);
        assertEquals(2, bench.hits.size(), "the other one is watched as before");
    }

    @Test
    void whatWasMissedOnSeveralVenuesComesInOnePiece() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        desk.add(AlertRequest.below(OTHER, OTHER_VENUE, of(200)));
        bench.price(205);
        bench.market.quote(OTHER_VENUE, 204, bench.clock.instant());
        bench.pass(Duration.ofMinutes(1));
        desk.close();
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:05", new double[]{203, 203, 198, 199});
        bench.clock.set("2027-03-10T12:00");
        bench.restart().start();
        assertEquals(1, bench.hits.size());
        assertEquals(2, bench.hits.getFirst().size());
    }

    @Test
    void aPriceOutsideTheMissedTimeDoesNotCount() {
        AlertDesk desk = bench.start();
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T09:50", new double[]{205, 206, 195, 205});
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        bench.pass(Duration.ofMinutes(1));
        desk.close();
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:30", new double[]{205, 206, 204, 205});
        bench.clock.set("2027-03-10T11:00");
        bench.restart().start();
        assertTrue(bench.hits.isEmpty(), bench.told().toString());
        bench.price(199);
        assertEquals(1, bench.hits.size());
        assertFalse(bench.hits.getFirst().getFirst().last().missed());
    }

    @Test
    void withoutCandlesTheNextPriceTellsWhatWasMissed() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        bench.pass(Duration.ofMinutes(1));
        desk.close();
        bench.market.historyDead = true;
        bench.clock.set("2027-03-10T12:00");
        bench.restart().start();
        bench.price(190);
        assertTrue(bench.hits.isEmpty(), "the candles are asked for again first");
        bench.pass(Duration.ofMinutes(3));
        bench.price(189);
        assertEquals(1, bench.hits.size());
        assertTrue(bench.hits.getFirst().getFirst().last().missed());
    }

    @Test
    void aLostConnectionIsShownAndMadeUpFor() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        assertEquals(AlertView.State.ARMED, desk.views().getFirst().state());
        desk.connected(false);
        AlertView view = desk.views().getFirst();
        assertEquals(AlertView.State.WAITING, view.state());
        assertEquals("Verbindung getrennt", view.waiting());
        bench.pass(Duration.ofMinutes(10));
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:04", new double[]{205, 205, 199, 204});
        int before = bench.market.subscriptions;
        desk.connected(true);
        assertEquals(before + 1, bench.market.subscriptions, "a new connection needs a new subscription");
        assertEquals(1, bench.hits.size());
        assertTrue(bench.hits.getFirst().getFirst().last().missed());
    }

    @Test
    void aShortInterruptionIsNone() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        desk.connected(false);
        bench.pass(Duration.ofMinutes(1));
        desk.connected(true);
        assertTrue(bench.market.requests.isEmpty());
        bench.price(199);
        assertFalse(bench.hits.getFirst().getFirst().last().missed());
    }

    @Test
    void aClosedVenueIsSaidSoAndDoesNotEndTheAlarm() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.clock.set("2027-03-10T17:29");
        desk.tick();
        bench.price(205);
        bench.pass(Duration.ofMinutes(30));
        assertEquals("Handelsplatz geschlossen", desk.views().getFirst().waiting());
        bench.pass(Duration.ofHours(15));
        bench.price(199);
        assertEquals("", desk.view(desk.all().getFirst().id()).orElseThrow().waiting());
        assertEquals(1, bench.hits.size());
    }

    @Test
    void aVenueWithoutPricesIsAskedAgain() {
        bench.market.dead = true;
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        desk.tick();
        assertEquals("kein Kurs von Demo", desk.views().getFirst().waiting());
        bench.market.dead = false;
        bench.pass(Duration.ofMinutes(1));
        bench.price(205);
        assertEquals("", desk.views().getFirst().waiting());
        bench.price(199);
        assertEquals(1, bench.hits.size());
    }

    @Test
    void anOpenVenueThatStandsStillIsAskedAnotherWay() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        bench.pass(Duration.ofMinutes(2));
        bench.market.newest = new MarketDataSnapshot.Quote(of(198), BigDecimal.ONE, bench.clock.instant());
        bench.pass(Duration.ofMinutes(2));
        assertEquals(List.of("Demo Industrie AG unter 200,00 €"), bench.told());
    }

    @Test
    void anEndEndsItAlsoWhileTheProgramWasOff() {
        AlertDesk desk = bench.start();
        Instant end = bench.clock.instant().plus(Duration.ofHours(1));
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)).until(end));
        desk.add(AlertRequest.below(DEMO, VENUE, of(190)).until(end));
        bench.price(205);
        bench.pass(Duration.ofMinutes(1));
        desk.close();
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T10:30", new double[]{205, 205, 199, 199});
        bench.market.candles(AggregationPeriod.ONE_MINUTE, "2027-03-10T11:30", new double[]{199, 199, 185, 186});
        bench.clock.set("2027-03-10T12:00");
        bench.restart().start();
        bench.pass(Duration.ofMinutes(1));
        assertEquals(List.of("Demo Industrie AG unter 200,00 €"), bench.told(), "the second mark was reached only after the end");
        assertEquals(Set.of(AlertView.State.FRESH, AlertView.State.EXPIRED),
                Set.copyOf(bench.desk.views().stream().map(AlertView::state).toList()));
        bench.desk.allSeen();
        assertTrue(bench.market.open.isEmpty(), "both are over and seen");
    }

    @Test
    void movingTheLineTurnsTheAlarmWhenItCrossesThePrice() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        assertEquals("unter 195,00 €", desk.move(alert.id(), of(195)).orElseThrow().text());
        bench.price(199);
        assertTrue(bench.hits.isEmpty());
        assertEquals("über 202,00 €", desk.move(alert.id(), of(202)).orElseThrow().text());
        bench.price(203);
        assertEquals(List.of("Demo Industrie AG über 202,00 €"), bench.told());
    }

    @Test
    void aProposalWatchesOnlyAfterTheUserAgreed() {
        AlertDesk desk = bench.start();
        Alert proposed = desk.propose(AlertRequest.below(DEMO, VENUE, of(200)).by("Handelsberater"));
        bench.price(205);
        bench.price(199);
        assertTrue(bench.hits.isEmpty());
        assertEquals(AlertView.State.PROPOSED, desk.views().getFirst().state());
        desk.arm(proposed.id());
        bench.price(205);
        bench.price(199);
        assertEquals(1, bench.hits.size());
        assertEquals("Handelsberater", bench.hits.getFirst().getFirst().by());
    }

    @Test
    void aDeletedAlarmComesBackAsItWas() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        bench.price(205);
        Alert removed = desk.remove(alert.id()).orElseThrow();
        assertTrue(desk.all().isEmpty());
        assertTrue(bench.store.kept.isEmpty());
        desk.restore(removed);
        bench.price(199);
        assertEquals(1, bench.hits.size());
    }

    @Test
    void aReminderComesAtItsTimeAndIsFoundByItsKey() {
        AlertDesk desk = bench.start();
        Instant when = bench.clock.instant().plus(Duration.ofMinutes(30));
        desk.add(AlertRequest.at(when).title("Demo US legt heute Zahlen vor").by("Ereigniskalender").key("event:1"));
        desk.add(AlertRequest.at(when.plus(Duration.ofMinutes(10))).title("Demo US legt heute Zahlen vor").key("event:1"));
        assertEquals(1, desk.all().size(), "the same key replaces the earlier one");
        bench.pass(Duration.ofMinutes(35));
        assertTrue(bench.hits.isEmpty());
        bench.pass(Duration.ofMinutes(6));
        Alert told = bench.hits.getFirst().getFirst();
        assertEquals("Demo US legt heute Zahlen vor", told.last().headline());
        assertFalse(told.last().missed());
        assertTrue(desk.find("event:1").isPresent());
        desk.remove("event:1");
        assertTrue(desk.all().isEmpty());
    }

    @Test
    void theOneThatWentOffShowsThePriceUntilItIsConfirmed() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.below(Bench.DEMO, Bench.VENUE, Bench.of(98.5)));
        bench.price(99.8);
        bench.price(98.2);
        bench.pass(Duration.ofMinutes(1));
        bench.price(97.4);
        assertEquals(Bench.of(97.4), desk.view(alert.id()).orElseThrow().spot().price());
        desk.seen(alert.id());
        assertTrue(bench.market.open.isEmpty(), "nobody looks at it any more");
    }

    @Test
    void anAlarmSetAgainWithItsKeyIsNoNews() {
        AlertDesk desk = bench.start();
        AlertRequest reminder = AlertRequest.at(bench.clock.instant().plus(Duration.ofHours(1))).title("Zahlen").key("event:1");
        desk.add(reminder);
        desk.add(reminder.note("verschoben"));
        assertEquals(1, bench.added.size());
        assertEquals("verschoben", desk.find("event:1").orElseThrow().note());
    }

    @Test
    void aReminderForAPastDateIsNotToldAfterwards() {
        AlertDesk desk = bench.start();
        Instant when = bench.clock.instant().plus(Duration.ofMinutes(30));
        desk.add(AlertRequest.at(when).title("Vorbei").until(when.plus(Duration.ofHours(1))));
        desk.add(AlertRequest.at(when).title("Steht noch bevor").until(when.plus(Duration.ofHours(9))));
        desk.close();
        bench.clock.set("2027-03-10T13:00");
        bench.restart().start();
        assertEquals(1, bench.hits.size());
        assertEquals("Steht noch bevor", bench.hits.getFirst().getFirst().last().headline());
        assertTrue(bench.hits.getFirst().getFirst().last().missed());
    }

    /** A source that knows what is in its list, however often it is asked. */
    private static final class Listed implements AlertSource {
        final List<Happening> known = new ArrayList<>();
        /** For how many alarms it was asked, one entry per question. */
        final List<Integer> asked = new ArrayList<>();
        private final String name;
        String missing = "";

        Listed(String name) {
            this.name = name;
        }

        @Override public String name() {
            return name;
        }

        @Override public Duration every() {
            return Duration.ofMinutes(5);
        }

        @Override public List<Happening> read(List<Alert> waiting) {
            asked.add(waiting.size());
            return List.copyOf(known);
        }

        @Override public String missing(Alert alert) {
            return missing;
        }
    }

    @Test
    void headlinesFromBeforeTheAlarmAreNoNews() {
        Listed news = new Listed(Happening.NEWS);
        Instant now = bench.clock.instant();
        news.known.add(headline("1", now.minusSeconds(600), "Demo Industrie AG baut ein Werk"));
        bench.desk.source(news);
        AlertDesk desk = bench.start();
        assertTrue(news.asked.isEmpty(), "no alarm waits for headlines");
        desk.add(AlertRequest.of(DEMO, null, new NewsCondition(List.of())).repeating());
        desk.tick();
        assertEquals(List.of(1), news.asked);
        assertTrue(bench.hits.isEmpty());
        news.known.add(headline("2", now.plusSeconds(60), "Demo Industrie AG hebt die Prognose an"));
        bench.pass(Duration.ofMinutes(6));
        assertEquals(1, bench.hits.size());
        assertEquals("ist in den Nachrichten: Demo Industrie AG hebt die Prognose an", bench.hits.getFirst().getFirst().last().sentence());
        bench.pass(Duration.ofMinutes(6));
        assertEquals(1, bench.hits.size(), "no headline is told twice");
        assertEquals(3, news.asked.size());
    }

    /** Analysts name no time: their first answer tells what was there before, whatever else happens until it comes. */
    @Test
    void whatASourceKnewBeforeItsFirstAnswerIsNoNews() {
        Listed ratings = new Listed(Happening.ANALYSTS);
        ratings.known.add(rating("Halten"));
        bench.desk.source(ratings);
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.of(DEMO, VENUE, new AnalystCondition()).repeating());
        bench.price(100);
        bench.price(101);
        assertEquals(of(100), desk.find(alert.id()).orElseThrow().createdPrice(), "the price it was set at");
        desk.tick();
        bench.price(102);
        bench.pass(Duration.ofMinutes(6));
        assertEquals(2, ratings.asked.size());
        assertTrue(bench.hits.isEmpty(), () -> "gemeldet: " + bench.hits);
        ratings.known.add(rating("Kaufen"));
        bench.pass(Duration.ofMinutes(6));
        assertEquals("hat eine neue Analystenbewertung: Kaufen", bench.hits.getFirst().getFirst().last().sentence());
    }

    private static Happening rating(String call) {
        return new Happening(Happening.ANALYSTS, call, null, call, "", Set.of(DEMO.isin()));
    }

    @Test
    void aSourceSaysWhyAnAlarmHearsNothing() {
        Listed insiders = new Listed(Happening.INSIDER);
        bench.desk.source(insiders);
        AlertDesk desk = bench.start();
        String id = desk.add(AlertRequest.of(DEMO, VENUE, new InsiderCondition(InsiderCondition.Trade.ANY))).id();
        assertEquals("", desk.view(id).orElseThrow().waiting());
        insiders.missing = "keine Insidermeldungen für diesen Wert";
        assertEquals("keine Insidermeldungen für diesen Wert", desk.view(id).orElseThrow().waiting());
        assertEquals(AlertView.State.WAITING, desk.view(id).orElseThrow().state());
    }

    /** E.g. without a login: the list that comes with it was there before, all of it. */
    @Test
    void aSourceWithoutAnAnswerHasNotBeenAsked() {
        Listed ratings = new Listed(Happening.ANALYSTS);
        ratings.missing = "Bewertungen erst nach der Anmeldung";
        bench.desk.source(ratings);
        AlertDesk desk = bench.start();
        desk.connected(false);
        desk.add(AlertRequest.of(DEMO, VENUE, new AnalystCondition()).repeating());
        bench.pass(Duration.ofMinutes(1));
        assertEquals(1, ratings.asked.size());
        ratings.missing = "";
        ratings.known.add(rating("Halten"));
        desk.connected(true);
        assertEquals(2, ratings.asked.size(), "a login is a reason to ask at once");
        assertTrue(bench.hits.isEmpty(), () -> "gemeldet: " + bench.hits);
        ratings.known.add(rating("Kaufen"));
        bench.pass(Duration.ofMinutes(6));
        assertEquals("hat eine neue Analystenbewertung: Kaufen", bench.hits.getFirst().getFirst().last().sentence());
    }

    @Test
    void whatASourceTellsByItselfIsMadeUpForSinceItsLastWord() {
        AlertDesk desk = bench.start();
        assertTrue(desk.answeredUntil(Happening.ORDERS).isEmpty(), "nobody waits for orders");
        Instant set = bench.clock.instant();
        desk.add(AlertRequest.of(null, null, new OrderCondition()).repeating());
        bench.pass(Duration.ofMinutes(10));
        assertEquals(set, desk.answeredUntil(Happening.ORDERS).orElseThrow(), "the program ran, but nobody has heard of the orders");
        desk.answered(Happening.ORDERS, List.of());
        Instant heard = bench.clock.instant();
        assertEquals(heard, desk.answeredUntil(Happening.ORDERS).orElseThrow());
        desk.close();

        Instant executed = heard.plus(Duration.ofHours(1));
        bench.clock.set(heard.plus(Duration.ofHours(5)));
        AlertDesk again = bench.restart();
        again.start();
        bench.pass(Duration.ofMinutes(10));
        assertEquals(heard, again.answeredUntil(Happening.ORDERS).orElseThrow(), "it does not count that the program runs again");
        List<Happening> order = List.of(new Happening(Happening.ORDERS, "1:100", executed, "Kauf 100 Stück Demo Industrie AG", "", Set.of(DEMO.id())));
        again.answered(Happening.ORDERS, order);
        assertEquals(1, bench.hits.size());
        assertTrue(bench.hits.getFirst().getFirst().last().missed());
        assertEquals(executed, bench.hits.getFirst().getFirst().last().time());
        again.answered(Happening.ORDERS, order);
        assertEquals(1, bench.hits.size(), "once is enough");
    }

    @Test
    void onlyWhatIsOlderThanThisRunWasMissed() {
        Listed news = new Listed(Happening.NEWS);
        bench.desk.source(news);
        bench.start().add(AlertRequest.of(DEMO, null, new NewsCondition(List.of())).repeating());
        bench.pass(Duration.ofMinutes(1));
        news.known.add(headline("1", bench.clock.instant(), "Demo Industrie AG baut ein Werk"));
        bench.pass(Duration.ofMinutes(6));
        assertFalse(bench.hits.getFirst().getFirst().last().missed(), "it is only late because nobody asks every second");
        bench.desk.close();
        Instant away = bench.clock.instant().plus(Duration.ofHours(1));
        news.known.add(headline("2", away, "Demo Industrie AG hebt die Prognose an"));
        bench.clock.set(away.plus(Duration.ofHours(1)));
        bench.restart().source(news);
        bench.start();
        bench.desk.tick();
        assertTrue(bench.hits.getLast().getFirst().last().missed());
        assertEquals(away, bench.hits.getLast().getFirst().last().time());
        assertNull(bench.hits.getLast().getFirst().last().price(), "the price of now was not the one of then");
    }

    private static Happening headline(String id, Instant time, String title) {
        return new Happening(Happening.NEWS, id, time, title, "", Set.of(DEMO.isin()));
    }

    @Test
    void everythingSurvivesARestart() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)).note("Notiz").by("Handelsideen").repeating());
        desk.add(AlertRequest.of(DEMO, VENUE, new ChangeCondition(ChangeCondition.Since.SET, ChangeCondition.Direction.DOWN, of(5))));
        bench.price(210);
        List<Alert> before = desk.all();
        desk.close();
        AlertDesk again = bench.restart();
        again.start();
        assertEquals(before.stream().map(Alert::line).toList(), again.all().stream().map(Alert::line).toList());
        assertEquals("−5 % seit 210,00 €", again.all().get(1).text());
        assertEquals("Notiz", again.all().getFirst().note());
        assertTrue(again.all().getFirst().repeating());
    }

    @Test
    void aKindThisVersionDoesNotKnowIsKept() {
        AlertStore.Stored odd = new AlertStore.Stored("odd1", DEMO, VENUE, "moon_phase", Map.of("phase", "full"), "", "", "", false, null, true, false,
                bench.clock.instant(), null, Map.of(), bench.clock.instant(), null);
        bench.store.kept = List.of(odd);
        AlertDesk desk = bench.start();
        assertEquals("Diese Alarmart kennt das Programm nicht.", desk.views().getFirst().waiting());
        desk.add(AlertRequest.below(DEMO, VENUE, of(200)));
        assertEquals("moon_phase", bench.store.kept.getFirst().kind());
        assertEquals(Map.of("phase", "full"), bench.store.kept.getFirst().settings());
    }

    @Test
    void alarmsSetBeforeTheKeptOnesAreReadDoNotOverwriteThem() {
        bench.start().add(AlertRequest.below(DEMO, VENUE, of(200)));
        AlertDesk again = bench.restart();
        again.add(AlertRequest.above(DEMO, VENUE, of(300)));
        assertEquals(1, bench.store.kept.size());
        again.start();
        assertEquals(2, again.all().size());
        assertEquals(2, bench.store.kept.size());
    }

    @Test
    void theNearestAlarmComesFirstAfterTheOnesThatWentOff() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.below(DEMO, VENUE, of(150)));
        desk.add(AlertRequest.above(DEMO, VENUE, of(210)));
        desk.add(AlertRequest.above(DEMO, VENUE, of(201)));
        bench.price(200);
        assertEquals(List.of("über 201,00 €", "über 210,00 €", "unter 150,00 €"), desk.views().stream().map(view -> view.alert().text()).toList());
        assertEquals("noch 0,5 %", desk.views().getFirst().distance().text());
        bench.price(211);
        assertEquals(AlertView.State.FRESH, desk.views().get(0).state());
        assertEquals(AlertView.State.FRESH, desk.views().get(1).state());
        assertEquals("unter 150,00 €", desk.views().get(2).alert().text());
    }

    @Test
    void anAlarmThatNeedsMoreCandlesThanAreThereGetsThem() {
        AlertDesk desk = bench.start();
        desk.add(AlertRequest.of(DEMO, VENUE, new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(5))));
        bench.price(200);
        int before = bench.market.requests.size();
        desk.add(AlertRequest.of(DEMO, VENUE, new ExtremeCondition(true)));
        assertEquals(before + 1, bench.market.requests.size());
        assertTrue(bench.market.requests.getLast().startDate().isBefore(LocalDate.of(2026, 3, 10)));
        desk.tick();
        bench.price(201);
        assertEquals(before + 1, bench.market.requests.size(), "once is enough");
    }

    /** The high a price has fallen from since the alarm was set is not forgotten because of another note. */
    @Test
    void anotherNoteDoesNotBeginTheWatchAnew() {
        AlertDesk desk = bench.start();
        Alert alert = desk.add(AlertRequest.of(DEMO, VENUE, new TrailingCondition(of(5))));
        bench.price(200);
        bench.price(220);
        Alert noted = desk.change(alert.id(), AlertRequest.of(DEMO, VENUE, new TrailingCondition(new BigDecimal("5.00"))).note("Gewinn absichern.").repeating())
                .orElseThrow();
        assertEquals("Gewinn absichern.", noted.note());
        assertTrue(noted.repeating());
        assertEquals(alert.created(), noted.created());
        bench.price(210);
        assertTrue(bench.hits.isEmpty(), "209 is five percent below the high");
        bench.price(208.9);
        assertEquals(1, bench.hits.size());

        bench.price(230);
        desk.change(alert.id(), AlertRequest.of(DEMO, VENUE, new TrailingCondition(of(10))).repeating());
        bench.price(208);
        assertEquals(1, bench.hits.size(), "207 is ten percent below the price at which it was changed");
        bench.price(206);
        assertEquals(2, bench.hits.size());
    }

    @Test
    void whoeverMayWaitHearsAtOnceWhatAnAlarmWouldDo() {
        AlertDesk desk = bench.start();
        bench.market.candles(AggregationPeriod.ONE_DAY, "2027-03-08T09:00", new double[]{200, 212, 198, 205}, new double[]{205, 208, 201, 204});
        AlertPreview high = desk.preview(AlertRequest.of(DEMO, VENUE, new ExtremeCondition(true)), Spot.of(of(200), bench.clock.instant()));
        assertEquals(0, of(212).compareTo(high.mark()));
        assertEquals("noch 6,0 %", high.way());
        AlertPreview below = desk.preview(AlertRequest.below(DEMO, VENUE, of(210)), Spot.of(of(200), bench.clock.instant()));
        assertTrue(below.already(), "the price is there already");
        assertTrue(desk.all().isEmpty(), "nothing was set");
    }
}
