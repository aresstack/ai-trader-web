package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AlertConditionsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instrument DEMO = new Instrument("demo-a", "Demo Industrie AG", "Demo", "EUR", "DEMO00000001", "DEMO01", BigDecimal.ONE, List.of("DEMO"));
    private static final Listing VENUE = new Listing(new ListingId("demo-a.DEMO"), "demo-a", "DEMO", "Demo", "EUR", BigDecimal.ONE);

    private static Instant at(String berlin) {
        return LocalDateTime.parse(berlin).atZone(BERLIN).toInstant();
    }

    private static BigDecimal of(double value) {
        return BigDecimal.valueOf(value);
    }

    /** One alarm that is looked at again and again, as the desk does it. */
    private static final class Watched {
        Alert alert;
        Spot spot;
        Instant now = at("2027-03-10T10:00");
        List<Candle> days = List.of();
        boolean running;
        Finding.Hit last;

        Watched(AlertCondition condition, Instrument instrument, double set) {
            this(condition, instrument, VENUE, set);
        }

        Watched(AlertCondition condition, Instrument instrument, Listing listing, double set) {
            alert = new Alert("a", instrument, listing, condition, "", "", "", true, null, true, false, now, of(set), AlertMemory.EMPTY, now, null);
        }

        /** An alarm that goes off a single time. */
        Watched once() {
            alert = new Alert(alert.id(), alert.instrument(), alert.listing(), alert.condition(), "", "", "", false, null, true, false, alert.created(),
                    alert.createdPrice(), alert.memory(), alert.watchedUntil(), null);
            return this;
        }

        String missing() {
            return alert.condition().missing(situation(List.of()));
        }

        /** How far it still is, as the list says it. */
        String way() {
            return alert.condition().distance(situation(List.of())).orElseThrow().text();
        }

        /** Whether it stands behind those that can still go off. */
        boolean behind() {
            return !alert.condition().already(situation(List.of())).isEmpty();
        }

        boolean look(List<Happening> happened) {
            Finding finding = alert.condition().check(situation(happened));
            alert = alert.with(finding.memory());
            last = finding.hit().orElse(null);
            return last != null;
        }

        Situation situation(List<Happening> happened) {
            return new Situation() {
                @Override public Instant time() { return now; }
                @Override public ZoneId zone() { return BERLIN; }
                @Override public Alert alert() { return alert; }
                @Override public Optional<Spot> price() { return Optional.ofNullable(spot); }
                @Override public List<Candle> bars(AggregationPeriod period) { return period == AggregationPeriod.ONE_DAY ? days : List.of(); }
                @Override public boolean running(AggregationPeriod period) { return running; }
                @Override public List<Happening> happened() { return happened; }
            };
        }

        boolean price(String berlin, double price, Double previousClose) {
            now = at(berlin);
            spot = new Spot(of(price), now, false, previousClose == null ? null : of(previousClose), null, null, null, null);
            return look(List.of());
        }
    }

    @Test
    void yesterdaysPriceInTheMorningIsNoMoveOfToday() {
        Watched watched = new Watched(new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(5)), DEMO, 100);
        assertFalse(watched.price("2027-03-10T10:00", 99, 100d));
        assertTrue(watched.price("2027-03-10T16:00", 94, 100d));
        // Next morning, before trading: still yesterday's price and yesterday's figures.
        watched.now = at("2027-03-11T08:00");
        assertFalse(watched.look(List.of()));
        assertFalse(watched.price("2027-03-11T09:01", 93, 94d));
        assertTrue(watched.price("2027-03-11T09:30", 89, 94d));
        assertEquals("ist heute um 5,3 % gefallen", watched.last.sentence());
    }

    @Test
    void eitherWayReportsBothSides() {
        Watched watched = new Watched(new ChangeCondition(ChangeCondition.Since.SET, ChangeCondition.Direction.ANY, of(2)), DEMO, 100);
        assertFalse(watched.price("2027-03-10T10:01", 101, null));
        assertTrue(watched.price("2027-03-10T10:02", 102.5, null));
        assertTrue(watched.price("2027-03-10T10:03", 97, null));
        assertEquals("−3,0 % seit dem Setzen", watched.last.headline());
        assertEquals("±2 % seit 100,00 €", watched.alert.text());
    }

    @Test
    void aShareThatSwingsAroundItsMarkAllDayHasToldEverythingOnce() {
        Watched watched = new Watched(new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(8)), DEMO, 100);
        assertFalse(watched.price("2027-03-10T10:00", 99, 100d));
        assertTrue(watched.price("2027-03-10T10:01", 91.5, 100d));
        assertFalse(watched.price("2027-03-10T10:02", 93.5, 100d));
        assertFalse(watched.price("2027-03-10T10:03", 91.5, 100d), "it has not recovered by a quarter of the fall");
        assertFalse(watched.price("2027-03-10T10:04", 94, 100d));
        assertTrue(watched.price("2027-03-10T10:05", 91.9, 100d));
    }

    @Test
    void whatHasBeenToldIsNotCalledNear() {
        Watched watched = new Watched(new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(8)), DEMO, 100);
        watched.price("2027-03-10T10:00", 95, 100d);
        assertEquals("noch 3,2 %", watched.way());
        assertFalse(watched.behind());
        assertTrue(watched.price("2027-03-10T10:01", 91.5, 100d));
        assertEquals("schon gemeldet", watched.way());
        watched.price("2027-03-10T10:02", 93.5, 100d);
        assertEquals("schon gemeldet", watched.way(), "it has not recovered by a quarter of the fall, so nothing would come");
        assertTrue(watched.behind());
        watched.price("2027-03-10T10:03", 95, 100d);
        assertEquals("noch 3,2 %", watched.way());
        assertTrue(watched.price("2027-03-10T10:04", 91.5, 100d));
        watched.price("2027-03-11T09:30", 91, 91.5);
        assertEquals("noch 7,5 %", watched.way(), "a new day begins anew");

        Watched either = new Watched(new ChangeCondition(ChangeCondition.Since.SET, ChangeCondition.Direction.ANY, of(2)), DEMO, 100);
        assertTrue(either.price("2027-03-10T10:01", 101, null) || either.price("2027-03-10T10:02", 102.5, null));
        assertEquals("schon gemeldet", either.way());
        either.price("2027-03-10T10:03", 99, null);
        assertEquals("noch 1,0 %", either.way(), "to the other side it is still open");
    }

    @Test
    void whatWasSoBeforeTheAlarmHasToComeBackFirst() {
        Watched change = new Watched(new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, of(5)), DEMO, 93);
        assertFalse(change.price("2027-03-10T10:00", 93, 100d));
        assertEquals("schon darunter", change.way());
        assertEquals("Der Kurs steht schon darunter. Es zählt, sobald er von oben wiederkommt.", change.alert.condition().already(change.situation(List.of())));

        Watched entry = new Watched(new EntryCondition(true, of(5), instrument -> Optional.of(new Money(of(100), "EUR"))), DEMO, 90);
        assertFalse(entry.price("2027-03-10T10:00", 90, null));
        assertEquals("schon darunter", entry.way());
        assertTrue(entry.behind());
        entry.price("2027-03-10T10:01", 97, null);
        assertEquals("noch 2,1 %", entry.way());

        Watched high = new Watched(new ExtremeCondition(true), DEMO, 102);
        high.days = List.of(day("2027-03-08", 100, 10), day("2027-03-09", 101, 10));
        assertFalse(high.price("2027-03-10T10:00", 102, null));
        assertEquals("schon darüber", high.way());
        high.days = List.of(day("2027-03-09", 101, 10), day("2027-03-10", 102, 10));
        assertTrue(high.price("2027-03-11T10:00", 103, null));
        high.price("2027-03-11T10:01", 101.5, null);
        assertEquals("schon gemeldet", high.way(), "a second high on the same day is none");
        assertTrue(high.behind());
    }

    @Test
    void theLastCloseComesFromTheCandlesWhereTheVenueNamesNone() {
        Watched watched = new Watched(new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.UP, of(5)), DEMO, 100);
        watched.days = List.of(day("2027-03-09", 100, 10), day("2027-03-10", 101, 10));
        watched.running = true;
        assertFalse(watched.price("2027-03-10T10:01", 104, null));
        assertTrue(watched.price("2027-03-10T10:02", 105.1, null));
    }

    private static Candle day(String date, double close, long volume) {
        return new Candle(LocalDate.parse(date).atStartOfDay(BERLIN).toInstant(), of(close), of(close), of(close), of(close), volume);
    }

    @Test
    void unusualTradingIsToldOnceADayAndNotWhenItWasSoBefore() {
        Watched watched = new Watched(new VolumeCondition(of(2)), DEMO, 100);
        List<Candle> days = new ArrayList<>();
        LocalDate start = LocalDate.parse("2027-02-01");
        for (int i = 0; i < 25; i++) days.add(day(start.plusDays(i).toString(), 100, 1000));
        watched.days = days;
        assertFalse(volume(watched, "2027-03-10T10:00", 900));
        assertFalse(volume(watched, "2027-03-10T15:00", 1900));
        assertFalse(watched.behind());
        assertTrue(volume(watched, "2027-03-10T16:00", 2500));
        assertEquals("wird heute ungewöhnlich stark gehandelt, 2,5-mal so viel wie üblich", watched.last.sentence());
        assertTrue(watched.behind(), "today it tells nothing more");
        assertFalse(volume(watched, "2027-03-10T17:00", 3500));
        Watched late = new Watched(new VolumeCondition(of(2)), DEMO, 100);
        late.days = days;
        assertFalse(volume(late, "2027-03-10T16:00", 2500));
        assertFalse(volume(late, "2027-03-10T17:00", 3500));
    }

    @Test
    void aVenueThatNamesNoVolumeSaysSoInsteadOfWaitingForEver() {
        Watched watched = new Watched(new VolumeCondition(of(2)), DEMO, 100);
        assertEquals("", watched.missing(), "the candles are still on their way");
        List<Candle> days = new ArrayList<>();
        for (int i = 1; i <= 9; i++) days.add(day("2027-03-0" + i, 100, 0));
        watched.days = days;
        assertEquals("kein Volumen von diesem Handelsplatz", watched.missing());
        watched.days = List.of(day("2027-03-08", 100, 1000), day("2027-03-09", 100, 1000));
        assertEquals("Kursverlauf zu kurz", watched.missing(), "a share that has just come to the market");
    }

    @Test
    void theHighAPriceFellFromStaysNamedOnceTheAlarmIsDone() {
        Watched once = new Watched(new TrailingCondition(of(3)), DEMO, 100).once();
        assertFalse(once.price("2027-03-10T10:01", 110, null));
        assertTrue(once.price("2027-03-10T10:02", 106, null));
        assertEquals("3 % unter dem Hoch (110,00 €)", once.alert.text());

        Watched always = new Watched(new TrailingCondition(of(3)), DEMO, 100);
        assertFalse(always.price("2027-03-10T10:01", 110, null));
        assertTrue(always.price("2027-03-10T10:02", 106, null));
        assertEquals("3 % unter dem Hoch (106,00 €)", always.alert.text(), "one for every time begins anew");
    }

    private static boolean volume(Watched watched, String berlin, double volume) {
        watched.now = at(berlin);
        watched.spot = new Spot(of(100), watched.now, false, null, null, null, null, of(volume));
        return watched.look(List.of());
    }

    @Test
    void aFurtherPurchaseMovesTheEntryAndIsNoLoss() {
        BigDecimal[] entry = {of(100)};
        Watched watched = new Watched(new EntryCondition(true, of(5), instrument -> Optional.ofNullable(entry[0]).map(paid -> new Money(paid, "EUR"))),
                DEMO, 100);
        assertFalse(watched.price("2027-03-10T10:01", 98, null));
        assertEquals("5 % unter Einstand (95,00 €)", watched.alert.text());
        entry[0] = of(110);
        assertFalse(watched.price("2027-03-10T10:02", 98, null), "the price has not moved, only the entry");
        entry[0] = null;
        assertFalse(watched.price("2027-03-10T10:03", 106, null), "while the depot is not loaded the last known entry counts");
        assertTrue(watched.price("2027-03-10T10:04", 104, null));
        assertEquals("liegt 5,5 % unter deinem Einstandskurs von 110,00 €", watched.last.sentence());
    }

    @Test
    void whatWasPaidInAnotherCurrencyIsNotCompared() {
        Watched watched = new Watched(new EntryCondition(true, of(5), instrument -> Optional.of(new Money(of(110), "USD"))), DEMO, 100);
        assertFalse(watched.price("2027-03-10T10:01", 120, null));
        assertFalse(watched.price("2027-03-10T10:02", 90, null));
        assertEquals("Einstand in USD, Kurs in EUR", watched.alert.condition().missing(watched.alert));
        assertEquals("Einstandskurs fehlt", new EntryCondition(true, of(5), instrument -> Optional.empty()).missing(watched.alert));
    }

    @Test
    void whatWasPaidInEurosCountsForAPriceInDollars() {
        BigDecimal[] dollars = {of(1.25)};
        Money[] paid = {new Money(of(100), "EUR")};
        EntryCondition.Entries entries = new EntryCondition.Entries() {
            @Override public Optional<Money> entry(Instrument instrument) {
                return Optional.ofNullable(paid[0]);
            }

            @Override public Optional<Money> in(Money price, String currency) {
                return dollars[0] == null ? Optional.empty() : Optional.of(new Money(price.amount().multiply(dollars[0]), currency));
            }
        };
        Listing nyse = new Listing(new ListingId("demo-a.XNYS"), "demo-a", "XNYS", "NYSE", "USD", BigDecimal.ONE);
        Watched watched = new Watched(new EntryCondition(true, of(5), entries), DEMO, nyse, 130);
        assertEquals("5 % unter Einstand (118,75 $)", watched.alert.text());
        assertFalse(watched.price("2027-03-10T10:01", 122, null));
        dollars[0] = of(1.26);
        assertFalse(watched.price("2027-03-10T10:02", 122, null), "the mark moves with the exchange rate to 119.70");
        paid[0] = null;
        assertEquals("5 % unter Einstand (119,70 $)", watched.alert.text(), "also while the depot is not loaded");
        assertEquals("", watched.alert.condition().missing(watched.alert));
        assertTrue(watched.price("2027-03-10T10:03", 119, null), "a moving rate has not made it forget that the price was above");
        assertEquals("liegt 5,6 % unter deinem Einstandskurs von 126,00 $ (100,00 €)", watched.last.sentence());

        dollars[0] = null;
        assertEquals("Einstand in EUR, Kurs in USD", watched.alert.condition().missing(watched.alert));
        assertFalse(watched.price("2027-03-10T10:04", 80, null), "without a rate nothing is compared");
    }

    @Test
    void everyOpenOrderIsAnnouncedOnce() {
        List<NearOrderCondition.Order> orders = new ArrayList<>(List.of(new NearOrderCondition.Order("1", of(95), "Kauf-Limit")));
        Watched watched = new Watched(new NearOrderCondition(of(1), instrument -> orders), DEMO, 100);
        assertFalse(watched.price("2027-03-10T10:01", 97, null));
        assertTrue(watched.price("2027-03-10T10:02", 95.5, null));
        assertEquals("ist nur noch 0,5 % von deiner Order bei 95,00 € entfernt", watched.last.sentence());
        assertFalse(watched.price("2027-03-10T10:03", 95.2, null));
        orders.add(new NearOrderCondition.Order("2", of(95.1), "Kauf-Limit"));
        assertTrue(watched.price("2027-03-10T10:04", 95.11, null));
    }

    @Test
    void theKnockOutIsMeasuredAtTheUnderlying() {
        Listing underlying = new Listing(new ListingId("demo-i.DEMO"), "demo-i", "DEMO", "Demo", "PKT", BigDecimal.ONE);
        Watched watched = new Watched(new KnockOutCondition(of(3), product -> Optional.of(new KnockOutCondition.Barrier(underlying, "Demo Index", of(970), true))),
                DEMO, 10);
        assertEquals(underlying, watched.alert.condition().follows(watched.alert));
        assertFalse(watched.price("2027-03-10T10:01", 1050, null));
        assertTrue(watched.price("2027-03-10T10:02", 995, null));
        assertEquals("nur noch 2,5 % bis Knock-out", watched.last.headline());
        assertEquals("Demo Index 995,00 Pkt., Schwelle 970,00 Pkt.", watched.last.detail());
        assertEquals("2,5 % bis Knock-out", watched.alert.condition().distance(watched.situation(List.of())).orElseThrow().text());
    }

    @Test
    void wordsAreFoundAtTheirBeginning() {
        Watched watched = new Watched(new NewsCondition(List.of("Zoll", "ION")), null, 0);
        assertFalse(watched.look(List.of(news("0", "2027-03-10T10:01", "Aktion im Markt"))));
        assertTrue(watched.look(List.of(news("0", "2027-03-10T10:01", "Aktion im Markt"), news("1", "2027-03-10T10:02", "Neuer Zollstreit"))));
        assertEquals("Neue Nachricht zu Zoll oder ION: Neuer Zollstreit", watched.last.sentence());
        assertEquals(at("2027-03-10T10:02"), watched.last.time());
        assertFalse(watched.look(List.of(news("1", "2027-03-10T10:02", "Neuer Zollstreit"))));
        assertThrows(IllegalArgumentException.class, () -> new ScreenerCondition("", ""));
    }

    private static Happening news(String id, String berlin, String title) {
        return new Happening(Happening.NEWS, id, at(berlin), title, "", Set.of());
    }

    @Test
    void whatHasNoTimeCountsAsKnownAtTheFirstLookOnly() {
        Watched watched = new Watched(new AnalystCondition(), DEMO, 100);
        Happening old = new Happening(Happening.ANALYSTS, "old", null, "Demo Bank: Halten", "", Set.of("DEMO00000001"));
        Happening fresh = new Happening(Happening.ANALYSTS, "new", null, "Demo Bank: Kaufen", "", Set.of("DEMO00000001"));
        assertFalse(watched.look(List.of(old)));
        assertTrue(watched.look(List.of(old, fresh)));
        assertEquals("hat eine neue Analystenbewertung: Demo Bank: Kaufen", watched.last.sentence());
    }

    @Test
    void theDayOfARatingTellsWhetherItIsNews() {
        // Set on the 10th, then the program was off; so this is the first look.
        Watched watched = new Watched(new AnalystCondition(), DEMO, 100);
        watched.now = at("2027-03-15T09:00");
        assertTrue(watched.look(List.of(rating("Halten", "2027-03-10"), rating("Kaufen", "2027-03-12"))));
        assertEquals("Demo Bank: Kaufen", watched.last.detail(), "the one of the day it was set was there before, as far as anybody can tell");
        assertEquals(at("2027-03-12T00:00"), watched.last.time(), "of three days ago, not of now");
        assertFalse(watched.look(List.of(rating("Halten", "2027-03-10"), rating("Kaufen", "2027-03-12"))));
        assertFalse(watched.look(List.of(rating("Halten", "2027-03-01"))), "a login has made the list longer, that is no news");
        assertTrue(watched.look(List.of(rating("Verkaufen", "2027-03-09"))), "what comes in a day late is");
        assertTrue(watched.look(List.of(rating("Aufstocken", "2027-03-15"))));
        assertNull(watched.last.time(), "of today: that is now");
        watched.now = at("2027-05-10T09:00");
        assertFalse(watched.look(List.of(rating("Halten", "2027-04-01"))), "nobody calls it news after a month");
    }

    private static Happening rating(String call, String day) {
        return new Happening(Happening.ANALYSTS, day + call, null, "Demo Bank: " + call, "", Set.of("DEMO00000001"), Map.of(Happening.DAY, day));
    }

    @Test
    void severalOrdersAreToldTogether() {
        Watched watched = new Watched(new OrderCondition(), null, 0);
        List<Happening> orders = new ArrayList<>();
        for (int i = 1; i <= 5; i++) orders.add(new Happening(Happening.ORDERS, "o" + i, at("2027-03-10T10:0" + i), "Kauf " + i + " Stück Demo Industrie AG", "", Set.of()));
        assertTrue(watched.look(orders.subList(0, 1)));
        assertEquals("Order ausgeführt", watched.last.headline());
        assertEquals("Kauf 1 Stück Demo Industrie AG", watched.last.detail());
        assertEquals("Deine Order ist ausgeführt: Kauf 1 Stück Demo Industrie AG", watched.last.sentence());
        assertTrue(watched.look(orders.subList(0, 3)));
        assertEquals("2 Orders ausgeführt", watched.last.headline());
        assertEquals("Kauf 3 Stück Demo Industrie AG\nKauf 2 Stück Demo Industrie AG", watched.last.detail());
        assertEquals("2 deiner Orders sind ausgeführt, zuletzt Kauf 3 Stück Demo Industrie AG", watched.last.sentence());
        assertEquals(at("2027-03-10T10:03"), watched.last.time());
        assertFalse(watched.look(orders.subList(0, 3)));

        Watched fresh = new Watched(new OrderCondition(), null, 0);
        assertTrue(fresh.look(orders));
        assertTrue(fresh.last.detail().endsWith("Kauf 2 Stück Demo Industrie AG\nund 1 weitere"), fresh.last.detail());
    }

    @Test
    void aDateIsAnnouncedOnceBeforehand() {
        List<DateCondition.Due> dates = List.of(new DateCondition.Due(DateCondition.EARNINGS, LocalDate.parse("2027-03-12"), "Quartalszahlen", "vor Börsenbeginn"),
                new DateCondition.Due(DateCondition.DIVIDEND, LocalDate.parse("2027-03-10"), "Dividendentermin", ""));
        Watched watched = new Watched(new DateCondition(DateCondition.EARNINGS, 1, instrument -> dates), DEMO, 100);
        assertFalse(watched.look(List.of()));
        assertEquals("in 2 Tagen", watched.alert.condition().distance(watched.situation(List.of())).orElseThrow().text());
        watched.now = at("2027-03-11T08:00");
        assertTrue(watched.look(List.of()));
        assertEquals(": morgen Quartalszahlen, vor Börsenbeginn", watched.last.sentence());
        assertFalse(watched.look(List.of()));
    }

    @Test
    void aDateThatPassedUnnoticedIsToldLate() {
        List<DateCondition.Due> dates = new ArrayList<>(List.of(due(DateCondition.EARNINGS, "2027-03-09", "Quartalszahlen"),
                due(DateCondition.MEETING, "2027-03-12", "Hauptversammlung"), due(DateCondition.DIVIDEND, "2027-03-15", "ohne Dividende")));
        Watched watched = new Watched(new DateCondition("any", 0, instrument -> dates), DEMO, 100);
        assertFalse(watched.look(List.of()), "the figures came before the alarm");
        watched.now = at("2027-03-16T09:00");
        assertTrue(watched.look(List.of()));
        assertEquals("ohne Dividende, Hauptversammlung", watched.last.headline());
        assertEquals(": gestern ohne Dividende", watched.last.sentence());
        assertEquals("ohne Dividende: Montag, 15. März\nHauptversammlung: Freitag, 12. März", watched.last.detail());
        assertEquals(at("2027-03-15T00:00"), watched.last.time());
        assertFalse(watched.look(List.of()));
        assertEquals("noch kein Termin bekannt", watched.missing(), "there is nothing left to wait for");

        dates.add(due(DateCondition.MEETING, "2027-03-20", "Hauptversammlung"));
        assertEquals("", watched.missing());
        watched.now = at("2027-03-24T09:00");
        assertTrue(watched.look(List.of()));
        assertEquals(": am Samstag Hauptversammlung", watched.last.sentence());
        assertEquals("Samstag, 20. März", watched.last.detail());
        dates.add(due(DateCondition.MEETING, "2027-04-02", "Hauptversammlung"));
        watched.now = at("2027-04-12T09:00");
        assertTrue(watched.look(List.of()));
        assertEquals(": am 2. April Hauptversammlung", watched.last.sentence());
        dates.add(due(DateCondition.MEETING, "2027-04-20", "Hauptversammlung"));
        watched.now = at("2027-06-12T09:00");
        assertFalse(watched.look(List.of()), "too long ago to be worth a word");
    }

    private static DateCondition.Due due(String what, String day, String label) {
        return new DateCondition.Due(what, LocalDate.parse(day), label, "");
    }

    @Test
    void timesAreReadAsPeopleWriteThem() {
        AlertKind kind = new TimeCondition.Kind(Clock.fixed(at("2027-03-10T15:00"), BERLIN));
        assertEquals("2027-03-10T15:30", when(kind, "15:30"));
        assertEquals("2027-03-11T14:30", when(kind, "14.30 Uhr"), "that time has passed today");
        assertEquals("2027-03-11T09:00", when(kind, "morgen"));
        assertEquals("2027-03-11T08:15", when(kind, "morgen um 8:15"));
        assertEquals("2027-03-10T15:20", when(kind, "in 20 Minuten"));
        assertEquals("2027-03-24T14:30", when(kind, "24.3. 14:30"));
        assertEquals("2028-01-24T09:00", when(kind, "24.1."));
        assertEquals("2027-05-02T09:00", when(kind, "2.5.27"));
        assertEquals("2027-03-12T10:00", when(kind, "2027-03-12T10:00"));
        assertThrows(IllegalArgumentException.class, () -> when(kind, "bald"));
        assertThrows(IllegalArgumentException.class, () -> when(kind, "31.2."));
        assertThrows(IllegalArgumentException.class, () -> when(kind, "25:10"));
    }

    private static String when(AlertKind kind, String text) {
        return ((TimeCondition) kind.read(Map.of("when", text, "title", "x"))).when().atZone(BERLIN).toLocalDateTime().toString();
    }

    @Test
    void everyKindReadsWhatItWrote() {
        List<AlertCondition> conditions = List.of(PriceCondition.below(of(48.2)).closing(),
                new ChangeCondition(ChangeCondition.Since.SET, ChangeCondition.Direction.ANY, of(2.5)), new TrailingCondition(of(7)),
                new ExtremeCondition(false), new VolumeCondition(of(3)), new NewsCondition(List.of("Zoll", "Öl")),
                new InsiderCondition(InsiderCondition.Trade.ANY), new AnalystCondition(), new OrderCondition(),
                new TimeCondition(at("2027-03-12T10:00"), "Demo"), new ScreenerCondition("p1", "Rücksetzer"));
        List<AlertKind> kinds = List.of(new PriceCondition.Kind(), new ChangeCondition.Kind(), new TrailingCondition.Kind(), new ExtremeCondition.Kind(),
                new VolumeCondition.Kind(), new NewsCondition.Kind(), new InsiderCondition.Kind(share -> true), new AnalystCondition.Kind(), new OrderCondition.Kind(),
                new TimeCondition.Kind(Clock.systemUTC()), new ScreenerCondition.Kind(List::of));
        for (AlertCondition condition : conditions) {
            AlertKind kind = kinds.stream().filter(one -> one.id().equals(condition.kind())).findFirst().orElseThrow();
            assertEquals(condition, kind.read(condition.settings()));
        }
        assertEquals(kinds.size(), conditions.size());
    }

    @Test
    void numbersAreReadTheGermanWay() {
        assertEquals("1234.50", AlertText.read("1.234,50", "x").toPlainString());
        assertEquals("1234.50", AlertText.read("1,234.50 $", "x").toPlainString());
        assertEquals("24300", AlertText.read("24.300", "x").toPlainString());
        assertEquals("199.5", AlertText.read("199.5 €", "x").toPlainString());
        assertEquals("0.125", AlertText.read("0.125", "x").toPlainString());
        assertEquals("-5", AlertText.read("−5 %", "x").toPlainString());
        assertEquals("Der Kurs fehlt oder ist keine Zahl.", assertThrows(IllegalArgumentException.class, () -> AlertText.read("", "Der Kurs")).getMessage());
        assertEquals("1.234,50 €", AlertText.price(of(1234.5), "EUR"));
        assertEquals("0,0125 €", AlertText.price(new BigDecimal("0.0125"), "EUR"));
        assertEquals("24.300,00 Pkt.", AlertText.price(of(24300), "PKT"));
        assertEquals("−3,1 %", AlertText.signedPercent(-3.1));
        assertEquals("0,0 %", AlertText.signedPercent(-0.01));
    }
}
