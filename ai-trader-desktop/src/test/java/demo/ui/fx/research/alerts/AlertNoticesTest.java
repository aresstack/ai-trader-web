package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.AlertLists;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertReason;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.application.alerts.AlertStore;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.conditions.ChangeCondition;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.OrderCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the user is told about the alarms, from the desk that watches to the notices. */
class AlertNoticesTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instrument DEMO = new Instrument("demo-a", "Demo Industrie AG", "Demo", "EUR", "DEMO00000001", "DEMO01", BigDecimal.ONE, List.of("DEMO"));
    private static final Instrument OTHER = new Instrument("demo-b", "Demo Handel AG", "Demo", "EUR", "DEMO00000002", "DEMO02", BigDecimal.ONE, List.of("DEMO"));
    private static final Instrument THIRD = new Instrument("demo-c", "Demo Chemie AG", "Demo", "EUR", "DEMO00000003", "DEMO03", BigDecimal.ONE, List.of("DEMO"));

    private static final class Time extends Clock {
        Instant now = LocalDateTime.parse("2027-03-10T10:00").atZone(BERLIN).toInstant();

        @Override public ZoneId getZone() {
            return BERLIN;
        }

        @Override public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override public Instant instant() {
            return now;
        }
    }

    private static final class Market implements AlertMarket {
        final Map<String, Consumer<MarketDataSnapshot>> open = new HashMap<>();
        List<Candle> minutes = List.of();

        @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
            open.put(listing.instrumentId(), onQuote);
            return () -> open.remove(listing.instrumentId(), onQuote);
        }

        @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
            return new HistoricalDataSnapshot(listing, request.period(), request.period() == AggregationPeriod.ONE_MINUTE ? minutes : List.of(), null, null);
        }

        @Override public Optional<Listing> venue(Instrument instrument) {
            return Optional.of(listing(instrument));
        }

        @Override public TradingCalendar calendar(Listing listing) {
            return VenueCalendars.of("XETRA");
        }
    }

    private final Time clock = new Time();
    private final Market market = new Market();
    private final Notifications notifications = new Notifications();
    private final List<Notice> told = new ArrayList<>();
    private final List<Notice> mentioned = new ArrayList<>();
    private final List<String> settled = new ArrayList<>();
    private final List<String> opened = new ArrayList<>();
    private final List<DateCondition.Due> dates = new ArrayList<>();
    /** The one list the user has. */
    private final AlertLists lists = new AlertLists() {
        @Override public List<Listed> all() {
            return Stream.of(DEMO, OTHER, THIRD).map(instrument -> new Member(instrument, listing(instrument)))
                    .collect(Collectors.collectingAndThen(Collectors.toList(), members -> List.of(new Listed("mine", "Meine Werte", members,
                            instrument -> members.stream().anyMatch(member -> member.instrument().equals(instrument)), ""))));
        }

        @Override public Subscription onChange(Runnable listener) {
            return () -> { };
        }
    };
    private List<AlertStore.Stored> kept = List.of();
    private AlertReason reason = AlertReason.NONE;
    /** What is found out about an alarm once its card is up, and who does it. */
    private Consumer<AlertNotices.Card> found = card -> { };
    private Executor worker = Runnable::run;
    /** Whoever is asked for more fails. */
    private boolean broken;
    private final AlertNotices.Background background = new AlertNotices.Background() {
        @Override public AlertReason reason(Alert alert) {
            if (broken) throw new IllegalStateException("Quelle kaputt");
            return reason;
        }

        @Override public String german(String headline) {
            return headline.replace("cuts its outlook", "senkt die Prognose");
        }

        @Override public void find(Alert alert, AlertReason known, AlertNotices.Card card) {
            found.accept(card);
        }
    };
    private AlertDesk desk;
    private AlertNotices notices;

    private static Listing listing(Instrument instrument) {
        return new Listing(new ListingId(instrument.id() + ".DEMO"), instrument.id(), "DEMO", "Demo", "EUR", BigDecimal.ONE);
    }

    @BeforeEach void begin() {
        notifications.listen(told::add);
        notifications.onSettled(settled::add);
        start();
    }

    /** The program starts, a second time after it was closed. */
    private void start() {
        if (desk != null) {
            notices.close();
            desk.close();
        }
        desk = new AlertDesk(new AlertKinds().register(new PriceCondition.Kind()).register(new TimeCondition.Kind(clock)).register(new OrderCondition.Kind())
                .register(new DateCondition.Kind(instrument -> dates)).register(new ChangeCondition.Kind()), new AlertStore() {
            @Override public List<Stored> load() {
                return kept;
            }

            @Override public void save(List<Stored> alerts) {
                kept = List.copyOf(alerts);
            }
        }, market, clock, Runnable::run).lists(lists);
        notices = new AlertNotices(desk, notifications, (notice, stays) -> mentioned.add(notice), new AlertNotices.Places() {
            @Override public Runnable of(Alert alert) {
                if (broken) throw new IllegalStateException("Fenster kaputt");
                return () -> opened.add(alert.name());
            }

            @Override public Optional<Notice.Action> next(Alert alert) {
                if (broken) throw new IllegalStateException("Übungskonto kaputt");
                return Optional.empty();
            }

            @Override public Runnable list(Collection<String> first) {
                return () -> opened.add("Liste " + first.stream().map(id -> desk.find(id).orElseThrow().name()).toList());
            }
        }, background, task -> worker.execute(task), clock);
        desk.start(notices::remind);
    }

    private void price(Instrument instrument, String price) {
        clock.now = clock.now.plusSeconds(5);
        market.open.get(instrument.id()).accept(new MarketDataSnapshot(listing(instrument), "realtime",
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, clock.now)), Optional.empty(), Optional.empty(),
                Optional.of(new BigDecimal("100")), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), clock.now));
    }

    private Alert below(Instrument instrument, String mark) {
        return desk.add(AlertRequest.below(instrument, listing(instrument), new BigDecimal(mark)));
    }

    private void pass(Duration time) {
        Instant end = clock.now.plus(time);
        while (clock.now.isBefore(end)) {
            clock.now = clock.now.plusSeconds(30);
            desk.tick();
        }
    }

    @Test void anAlarmSaysWhatHappenedAndWhy() {
        reason = new AlertReason("nach den Zahlen von heute Morgen", "seit den Zahlen von heute Morgen", "", "");
        desk.add(AlertRequest.below(DEMO, listing(DEMO), new BigDecimal("98.50")).note("Nachkauf prüfen"));
        price(DEMO, "99.80");
        assertTrue(told.isEmpty());
        price(DEMO, "98.20");
        Notice notice = told.getFirst();
        assertEquals("Demo Industrie AG unter 98,50 €", notice.title());
        assertEquals("98,20 €, −1,8 % heute, nach den Zahlen von heute Morgen\nNachkauf prüfen", notice.text());
        assertEquals("Demo Industrie ist unter 98,50 Euro gefallen, minus 1,8 Prozent, seit den Zahlen von heute Morgen.", notice.spoken());
        assertEquals(Notice.Kind.ALARM, notice.kind());
        assertEquals(Notice.Move.DOWN, notice.move());
        notice.open().run();
        assertEquals(List.of("Demo Industrie AG"), opened);
    }

    @Test void aReportStandsBelowThePrice() {
        reason = new AlertReason("", "dazu gibt es eine Meldung", "06:35 gemeldet", "Demo Industrie cuts its outlook");
        below(DEMO, "98.50");
        price(DEMO, "99.80");
        price(DEMO, "98.20");
        assertEquals("98,20 €, −1,8 % heute\n\n06:35 gemeldet: Demo Industrie senkt die Prognose", told.getFirst().text());
        assertEquals("Demo Industrie ist unter 98,50 Euro gefallen, minus 1,8 Prozent, dazu gibt es eine Meldung.", told.getFirst().spoken());
    }

    @Test void theCardComesWhateverGoesWrongElsewhere() {
        below(DEMO, "98.50");
        price(DEMO, "99.80");
        broken = true;
        price(DEMO, "98.20");
        assertEquals(List.of("Demo Industrie AG unter 98,50 €"), told.stream().map(Notice::title).toList());
        assertEquals("98,20 €, −1,8 % heute", told.getFirst().text());
        assertEquals(List.of("Später"), told.getFirst().actions().stream().map(Notice.Action::label).toList());
    }

    @Test void whatIsFoundOutMeanwhileComesOntoTheSameCard() {
        List<Notice> later = new ArrayList<>();
        notifications.onAmended(later::add);
        reason = new AlertReason("", "dazu gibt es eine Meldung", "06:35 gemeldet", "Demo Industrie warns");
        List<Runnable> waiting = new ArrayList<>();
        worker = waiting::add;
        found = card -> {
            card.owned(List.of("Dein Call 100,00 €: 1,20 €, −22 % seit dem Kauf"));
            card.beside("Demo-Index: 15.020 Pkt, −0,4 % heute");
            card.reported("06:35 gemeldet: Demo Industrie warnt");
        };
        desk.add(AlertRequest.below(DEMO, listing(DEMO), new BigDecimal("98.50")).note("Nachkauf prüfen"));
        price(DEMO, "99.80");
        price(DEMO, "98.20");
        assertEquals("98,20 €, −1,8 % heute\nNachkauf prüfen\n\n06:35 gemeldet: Demo Industrie warns", told.getFirst().text(), "nobody waits for the rest");
        waiting.getFirst().run();
        assertEquals(1, told.size(), "it is no news");
        assertEquals("98,20 €, −1,8 % heute\nDemo-Index: 15.020 Pkt, −0,4 % heute\nNachkauf prüfen\n\n06:35 gemeldet: Demo Industrie warnt\n\n"
                + "Dein Call 100,00 €: 1,20 €, −22 % seit dem Kauf", later.getLast().text());
        assertEquals(told.getFirst().title(), later.getLast().title());
        assertEquals(later.getLast(), notifications.recent().getFirst());
    }

    @Test void whatBelongsToAnEarlierHitStaysOffTheNewCard() {
        List<Notice> later = new ArrayList<>();
        notifications.onAmended(later::add);
        List<Runnable> waiting = new ArrayList<>();
        worker = waiting::add;
        found = card -> card.beside("Zeile " + waiting.size());
        desk.add(AlertRequest.below(DEMO, listing(DEMO), new BigDecimal("98.50")).repeating());
        price(DEMO, "99.80");
        price(DEMO, "98.20");
        price(DEMO, "99.80");
        pass(Duration.ofHours(1));
        price(DEMO, "97.00");
        assertEquals(2, told.size());
        waiting.removeFirst().run();
        assertTrue(later.isEmpty(), later.toString());
        waiting.removeFirst().run();
        assertEquals(List.of("97,00 €, −3,0 % heute\nZeile 0"), later.stream().map(Notice::text).toList());
    }

    @Test void aCardAndItsAlarmAreConfirmedTogether() {
        Alert first = below(DEMO, "98.50"), second = below(OTHER, "50");
        price(DEMO, "99.80");
        price(OTHER, "51");
        price(DEMO, "98.20");
        price(OTHER, "49");
        assertEquals(2, told.size());
        notifications.settle(told.getFirst().id());
        assertFalse(desk.find(first.id()).orElseThrow().unseen(), "the card was put away");
        assertTrue(desk.find(second.id()).orElseThrow().unseen());
        settled.clear();
        desk.allSeen();
        assertEquals(List.of(AlertNotices.ALERT + second.id()), settled, "confirmed in the window, the card goes");
    }

    @Test void whatWasJustSetCanBeTakenBack() {
        below(DEMO, "98.50");
        Notice notice = mentioned.getFirst();
        assertEquals("Alarm gesetzt", notice.title());
        assertEquals("Demo Industrie AG unter 98,50 €", notice.text());
        assertEquals("Rückgängig", notice.actions().getFirst().label());
        notice.actions().getFirst().run().run();
        assertTrue(desk.all().isEmpty());

        mentioned.clear();
        desk.addAll(List.of(AlertRequest.below(DEMO, listing(DEMO), new BigDecimal("98")), AlertRequest.above(OTHER, listing(OTHER), new BigDecimal("60"))));
        assertEquals(List.of("2 Alarme gesetzt"), mentioned.stream().map(Notice::title).toList(), "one step, one card");
        assertEquals("Demo Industrie AG, Demo Handel AG", mentioned.getFirst().text());
    }

    @Test void aProposalAsksAndItsCardGoesWithTheAnswer() {
        Alert proposed = desk.propose(AlertRequest.below(DEMO, listing(DEMO), new BigDecimal("95")).by("Handelsberater").note("Letztes Tief"));
        Notice notice = mentioned.getFirst();
        assertEquals("Handelsberater schlägt einen Alarm vor", notice.title());
        assertEquals("Demo Industrie AG unter 95,00 €\nLetztes Tief", notice.text());
        price(DEMO, "94");
        assertTrue(told.isEmpty(), "it watches nothing before the user has agreed");
        assertEquals(List.of("Setzen", "Ablehnen"), notice.actions().stream().map(Notice.Action::label).toList());
        notice.actions().getFirst().run().run();
        assertFalse(desk.find(proposed.id()).orElseThrow().proposed());
        assertEquals(List.of(notice.id()), settled);

        desk.propose(AlertRequest.below(DEMO, listing(DEMO), new BigDecimal("90")).by("Handelsberater"));
        mentioned.getLast().actions().getLast().run().run();
        assertEquals(1, desk.all().size(), "declined, gone");
    }

    @Test void anAlarmPutOffComesAgainAndLeavesNothingBehind() {
        below(DEMO, "98.50");
        price(DEMO, "99.80");
        price(DEMO, "98.20");
        mentioned.clear();
        Notice.Action later = told.getFirst().actions().getFirst();
        assertEquals(List.of("In 5 Minuten", "In 15 Minuten", "In einer Stunde", "Morgen um 9 Uhr"), later.choices().stream().map(Notice.Action::label).toList());
        later.choices().get(1).run().run();
        notifications.settle(told.getFirst().id());
        assertEquals("Erinnerung gesetzt", mentioned.getFirst().title());
        pass(Duration.ofMinutes(14));
        assertEquals(1, told.size());
        price(DEMO, "97.40");
        pass(Duration.ofMinutes(2));
        Notice again = told.getLast();
        assertEquals("Demo Industrie AG: unter 98,50 €", again.title());
        assertEquals("97,40 €, −2,6 % heute", again.text(), "with the price of now");
        assertEquals(2, desk.all().size());
        notifications.settle(again.id());
        assertEquals(1, desk.all().size(), "the reminder has done its work");
    }

    @Test void whatWasMissedStandsOnOneCard() {
        below(DEMO, "98.50");
        below(OTHER, "50");
        price(DEMO, "99.80");
        price(OTHER, "51");
        // Closed at ten, opened again at noon; at half past ten both had fallen for a while.
        Instant half = LocalDateTime.parse("2027-03-10T10:30").atZone(BERLIN).toInstant();
        List<Candle> fallen = new ArrayList<>();
        for (int minute = 1; minute < 119; minute++) {
            Instant time = LocalDateTime.parse("2027-03-10T10:00").atZone(BERLIN).toInstant().plusSeconds(60L * minute);
            BigDecimal low = new BigDecimal(time.equals(half) ? "49" : "99");
            fallen.add(new Candle(time, new BigDecimal("99"), new BigDecimal("99"), low, new BigDecimal("99"), 100L));
        }
        market.minutes = fallen;
        clock.now = LocalDateTime.parse("2027-03-10T12:00").atZone(BERLIN).toInstant();
        mentioned.clear();
        start();
        assertEquals(1, told.size(), told.stream().map(Notice::title).toList().toString());
        Notice notice = told.getFirst();
        assertEquals("2 Alarme, während du weg warst", notice.title());
        assertEquals("Demo Industrie AG unter 98,50 €, 10:30 Uhr\n\nDemo Handel AG unter 50,00 €, 10:30 Uhr", notice.text());
        notice.open().run();
        assertEquals(List.of("Liste [Demo Industrie AG, Demo Handel AG]"), opened);
        assertTrue(mentioned.isEmpty(), "nothing was set now");

        // Not confirmed: the next start tells it again.
        told.clear();
        clock.now = clock.now.plusSeconds(60);
        start();
        assertEquals(List.of("2 Alarme, während du weg warst"), told.stream().map(Notice::title).toList());
        notifications.settle(told.getFirst().id());
        assertTrue(desk.all().stream().noneMatch(Alert::unseen));
    }

    @Test void aSingleMissedOneSaysWhenAndHowItStandsNow() {
        below(DEMO, "98.50");
        price(DEMO, "99.80");
        Instant fell = LocalDateTime.parse("2027-03-10T10:30").atZone(BERLIN).toInstant();
        market.minutes = List.of(new Candle(fell, new BigDecimal("99"), new BigDecimal("99"), new BigDecimal("98"), new BigDecimal("98.9"), 100L));
        clock.now = LocalDateTime.parse("2027-03-10T12:00").atZone(BERLIN).toInstant();
        start();
        Notice notice = told.getFirst();
        assertEquals("Demo Industrie AG unter 98,50 €", notice.title());
        assertEquals("10:30 Uhr, während du weg warst", notice.text());
        assertEquals("Während du weg warst: Demo Industrie ist unter 98,50 Euro gefallen.", notice.spoken());
    }

    // ── An alarm for a whole list ──────────────────────────────

    private Alert each(String percent) {
        return desk.add(AlertRequest.of(null, null, new ListCondition("mine", "Meine Werte",
                new ChangeCondition(ChangeCondition.Since.TODAY, ChangeCondition.Direction.DOWN, new BigDecimal(percent)))).repeating());
    }

    @Test void whatAListReportsIsOneCardFromTheSecondOn() {
        List<Notice> later = new ArrayList<>();
        notifications.onAmended(later::add);
        Alert whole = each("5");
        assertEquals("Jeder in „Meine Werte“ −5 % heute", mentioned.getFirst().text());
        for (Instrument one : List.of(DEMO, OTHER, THIRD)) price(one, "99.80");
        price(OTHER, "94.80");
        Notice alone = told.getFirst();
        assertEquals("Demo Handel AG heute −5,2 %", alone.title());
        assertEquals("94,80 €\nAus „Meine Werte“", alone.text(), "it says why somebody who never set an alarm on this share gets one");
        assertEquals(List.of(), alone.lines());

        price(DEMO, "94");
        Notice both = told.getLast();
        assertEquals(2, told.size());
        assertEquals("2 Alarme aus „Meine Werte“", both.title());
        assertEquals(List.of("Demo Handel AG −5,2 %, 10:00 Uhr", "Demo Industrie AG −6,0 %, 10:00 Uhr"), both.lines().stream().map(Notice.Line::text).toList());
        assertEquals(both.lines().stream().map(Notice.Line::text).collect(Collectors.joining("\n\n")), both.text());
        assertEquals("2 Alarme aus Meine Werte. Zuletzt: Demo Industrie ist heute um 6 Prozent gefallen.", both.spoken());
        assertEquals(Notice.Move.DOWN, both.move());
        assertTrue(settled.contains(alone.id()), "the first card goes");
        assertEquals(2, desk.unseen().size(), "but nobody has seen it");

        // The third one a moment later joins without a sound.
        price(THIRD, "94.90");
        assertEquals(2, told.size());
        assertEquals("3 Alarme aus „Meine Werte“", later.getLast().title());
        assertEquals("Demo Chemie AG −5,1 %, 10:00 Uhr", later.getLast().lines().getLast().text(), "below the others, so that no line moves away under the mouse");
        later.getLast().open().run();
        assertEquals(List.of("Liste [Demo Handel AG, Demo Industrie AG, Demo Chemie AG]"), opened);

        // A line leads to its security, and the card is about the others from then on.
        opened.clear();
        later.getLast().lines().get(1).open().run();
        assertEquals(List.of("Demo Industrie AG"), opened);
        assertEquals("2 Alarme aus „Meine Werte“", later.getLast().title());
        assertEquals(List.of("Demo Handel AG −5,2 %, 10:00 Uhr", "Demo Chemie AG −5,1 %, 10:00 Uhr"), later.getLast().lines().stream().map(Notice.Line::text).toList());
        notifications.settle(both.id());
        assertEquals(List.of(), desk.unseen(), "put away, all of it is confirmed");
        assertTrue(desk.find(whole.id()).orElseThrow().on());

        // The next one is the first of a new story.
        pass(Duration.ofHours(2));
        price(OTHER, "99");
        price(OTHER, "94.70");
        assertEquals("Demo Handel AG heute −5,3 %", told.getLast().title());
        assertEquals(3, told.size());
    }

    @Test void aListThatGoesOnReportingIsHeardOnceAMinute() {
        each("5");
        for (Instrument one : List.of(DEMO, OTHER, THIRD)) price(one, "99.80");
        price(OTHER, "94.80");
        price(DEMO, "94");
        pass(Duration.ofMinutes(2));
        price(THIRD, "94.90");
        assertEquals(List.of("Demo Handel AG heute −5,2 %", "2 Alarme aus „Meine Werte“", "3 Alarme aus „Meine Werte“"), told.stream().map(Notice::title).toList());
        assertEquals("3 Alarme aus Meine Werte. Zuletzt: Demo Chemie ist heute um 5,1 Prozent gefallen.", told.getLast().spoken());
        desk.allSeen();
        assertTrue(settled.contains(told.getLast().id()), "confirmed in the window, the card goes");
    }

    @Test void whatAListReportedYesterdayIsToldAtTheNextStart() {
        each("5");
        for (Instrument one : List.of(DEMO, OTHER, THIRD)) price(one, "99.80");
        price(OTHER, "94.80");
        price(DEMO, "94");
        String shared = told.getLast().id();
        clock.now = LocalDateTime.parse("2027-03-11T08:00").atZone(BERLIN).toInstant();
        told.clear();
        settled.clear();
        start();
        assertEquals(List.of("2 Alarme, während du weg warst"), told.stream().map(Notice::title).toList());
        assertEquals("Demo Industrie AG −6,0 %, gestern 10:00\n\nDemo Handel AG −5,2 %, gestern 10:00", told.getFirst().text(), "not „heute“ any more");
        assertTrue(settled.contains(shared), "the history of yesterday need not be read as well");
        assertEquals(2, desk.unseen().size());

        // One of them goes off again: it has a card of its own now, and the other one stays on that of the absence.
        List<Notice> later = new ArrayList<>();
        notifications.onAmended(later::add);
        price(OTHER, "99");
        price(OTHER, "94");
        assertEquals("Demo Handel AG heute −6,0 %", told.getLast().title());
        assertEquals("Ein Alarm, während du weg warst", later.getLast().title());
        assertEquals("Demo Industrie AG −6,0 %, gestern 10:00", later.getLast().text());
    }

    /** The connection is gone for half an hour, and in the middle of it the price was there for a minute. */
    private void interrupted(String low) {
        desk.connected(false);
        BigDecimal usual = new BigDecimal("99");
        market.minutes = List.of(new Candle(clock.now.plusSeconds(600), usual, usual, new BigDecimal(low), usual, 100L));
        clock.now = clock.now.plusSeconds(1800);
        desk.connected(true);
        pass(Duration.ofMinutes(3));
    }

    @Test void aCardThatTakesOverConfirmsNothing() {
        Alert first = below(DEMO, "98.50"), second = below(OTHER, "50");
        price(DEMO, "99.80");
        price(OTHER, "99.80");
        interrupted("98");
        assertEquals(List.of("Demo Industrie AG unter 98,50 €"), told.stream().map(Notice::title).toList());
        interrupted("49");
        assertEquals("2 Alarme, während der Unterbrechung", told.getLast().title());
        assertTrue(settled.contains(AlertNotices.ALERT + first.id()), "the card of the first one goes");
        assertEquals(List.of(first.id(), second.id()), desk.unseen().stream().map(Alert::id).toList(), "but nobody has confirmed it");
    }

    @Test void anOrderAndADateOfTheAbsenceAreNamed() {
        dates.add(new DateCondition.Due(DateCondition.EARNINGS, LocalDate.of(2027, 3, 12), "Quartalszahlen", "vor Börsenbeginn"));
        desk.add(AlertRequest.of(DEMO, null, desk.kinds().create(DateCondition.KIND, Map.of("days", "0"))));
        desk.add(AlertRequest.of(null, null, desk.kinds().create(OrderCondition.KIND, Map.of())));
        clock.now = LocalDateTime.parse("2027-03-15T10:00").atZone(BERLIN).toInstant();
        start();
        assertEquals("Demo Industrie AG: Quartalszahlen", told.getLast().title());
        assertEquals("Freitag, während du weg warst\nFreitag, 12. März, vor Börsenbeginn", told.getLast().text());

        Instant executed = LocalDateTime.parse("2027-03-11T15:30").atZone(BERLIN).toInstant();
        desk.answered(Happening.ORDERS, List.of(new Happening(Happening.ORDERS, "17:10", executed, "Kauf 10 Stück Demo Industrie AG zu 98,00 €", "", Set.of(DEMO.id()))));
        assertEquals("2 Alarme, während du weg warst", told.getLast().title());
        assertEquals("Demo Industrie AG: Quartalszahlen, Freitag, 12. März, vor Börsenbeginn\n\nKauf 10 Stück Demo Industrie AG zu 98,00 €, Donnerstag 15:30",
                told.getLast().text());
    }
}
