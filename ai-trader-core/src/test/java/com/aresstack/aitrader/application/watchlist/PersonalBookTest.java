package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertKinds;
import com.aresstack.aitrader.application.alerts.AlertMarket;
import com.aresstack.aitrader.application.alerts.AlertStore;
import com.aresstack.aitrader.application.briefing.SecurityNote;
import com.aresstack.aitrader.application.briefing.SecurityNotes;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static com.aresstack.aitrader.application.watchlist.Watching.BERLIN;
import static com.aresstack.aitrader.application.watchlist.Watching.ENTRY;
import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.ISIN;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static com.aresstack.aitrader.application.watchlist.Watching.price;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersonalBookTest {
    private final Time clock = new Time();
    private final Market market = new Market();
    private final AlertDesk desk = new AlertDesk(new AlertKinds().register(new PriceCondition.Kind()), AlertStore.none(), market, clock, Runnable::run);
    private final SecurityNotes notes = new SecurityNotes(SecurityNotes.Store.inMemory(), clock);
    private final WishPrices wishes = new WishPrices(WishPrices.Store.inMemory());
    private final PersonalBook book = new PersonalBook(notes, wishes, new WishAlarms(desk, clock), clock);
    private final Watched value = Watching.watched(price("110", "108"));

    PersonalBookTest() {
        desk.start();
    }

    private Personal own() {
        return book.of(ENTRY);
    }

    private List<String> alarms() {
        return desk.all().stream().filter(Alert::on).map(Alert::line).toList();
    }

    @Test void aNoteIsTheOneOtherWindowsShow() {
        notes.add(ISIN, "Demo Corp", "Hermes", "Rat des Beraters");
        clock.pass(60);
        book.write(value, "Warten auf die Zahlen", null, false);
        assertEquals("Warten auf die Zahlen", own().note());
        assertEquals(List.of("Warten auf die Zahlen", "Rat des Beraters"), notes.of(ISIN).stream().map(SecurityNote::text).toList());
        assertEquals(1, book.more(ENTRY), "the advisor's");
        clock.pass(60);
        notes.add(ISIN, "Demo Corp", SecurityNote.USER, "Zahlen waren gut");
        assertEquals("Zahlen waren gut", own().note(), "written on the page of the share");
        book.write(value, "Zahlen waren sehr gut", null, false);
        assertEquals(List.of("Zahlen waren sehr gut", "Warten auf die Zahlen", "Rat des Beraters"), notes.of(ISIN).stream().map(SecurityNote::text).toList(),
                "a change writes no second one");
    }

    @Test void whatWasWrittenCanBeTakenBack() {
        book.write(value, "Erste Idee", book.wish(value, d("98.5")), true);
        Personal before = own();
        String id = notes.of(ISIN).getFirst().id();
        Runnable back = book.write(value, "", null, false);
        assertEquals(Personal.NOTHING, own());
        assertEquals(List.of(), alarms());
        back.run();
        assertEquals(before, own());
        assertEquals(id, notes.of(ISIN).getFirst().id(), "the very note, not a new one");
        assertEquals(List.of("Demo Corp unter 98,50 $"), alarms());

        back = book.write(value, "Andere Idee", book.wish(value, d("90")), false);
        assertEquals("Andere Idee", own().note());
        back.run();
        assertEquals(before, own());

        book.write(value, "", null, false).run();
        Runnable first = new PersonalBook(notes, wishes, null, clock).write(Watching.watched(null), "", null, false);
        first.run();
        assertEquals(before.note(), own().note());
    }

    @Test void theFirstNoteGoesAwayAgain() {
        book.write(value, "Nur kurz", book.wish(value, d("98.5")), false).run();
        assertEquals(Personal.NOTHING, own());
        assertEquals(List.of(), notes.all());
    }

    @Test void aWishKeepsTheSideItWasNotedDownFrom() {
        WishPrice wish = book.wish(value, d("98.5"));
        assertEquals(PriceCondition.Side.BELOW, wish.side(null));
        assertEquals(d("110"), wish.from());
        book.write(value, "", wish, false);
        clock.pass(60);
        Watched fallen = Watching.watched(price("97", "110"));
        assertEquals(wish, book.wish(fallen, d("98.50")), "the same price again is the same wish");
        WishPrice other = book.wish(fallen, d("99"));
        assertEquals(PriceCondition.Side.ABOVE, other.side(null), "from 97 it is a rise");
        assertEquals("99,00 $", other.text());
    }

    @Test void theAlarmFollowsTheWish() {
        List<List<Alert>> told = new ArrayList<>();
        desk.onAdded(told::add);
        book.write(value, "", book.wish(value, d("98.5")), true);
        assertTrue(own().alarm());
        assertEquals(List.of("Demo Corp unter 98,50 $"), alarms());
        assertEquals("Dein Wunschkurs.", desk.all().getFirst().note());
        assertEquals(1, told.size());

        book.write(value, "", book.wish(value, d("95")), true);
        assertEquals(List.of("Demo Corp unter 95,00 $"), alarms());
        book.write(value, "", book.wish(value, d("120")), true);
        assertEquals(List.of("Demo Corp über 120,00 $"), alarms());
        assertEquals(1, told.size(), "it is still the same alarm");

        book.alarm(value, false);
        assertFalse(own().alarm());
        assertEquals("120,00 $", own().wish().text(), "the wish stays");
        assertEquals(List.of(), desk.all());
        book.alarm(value, true);
        assertEquals(List.of("Demo Corp über 120,00 $"), alarms());
        book.write(value, "", null, true);
        assertEquals(List.of(), desk.all(), "without a wish there is nothing to ring for");
    }

    @Test void whoeverTakesTheAlarmAwayElsewhereKeepsTheWish() {
        book.write(value, "", book.wish(value, d("98.5")), true);
        AtomicInteger told = new AtomicInteger();
        book.onChange(told::incrementAndGet);
        desk.remove(desk.all().getFirst().id());
        assertEquals(1, told.get());
        assertFalse(own().alarm());
        assertEquals("98,50 $", own().wish().text());
    }

    @Test void anAlarmThatHasGoneOffWaitsNoLonger() {
        book.write(value, "", book.wish(value, d("98.5")), true);
        market.quote(price("99", "110"));
        assertTrue(own().alarm());
        market.quote(price("98", "110"));
        assertFalse(own().alarm());
        assertEquals("98,50 $", own().wish().text());
        AlarmHints alarms = new AlarmHints(desk);
        assertEquals(List.of("Alarm ausgelöst"), Watching.texts(alarms.hints(value)));
        book.alarm(value, true);
        assertEquals(1, desk.all().size(), "set again, it takes the place of the old one");
        assertEquals(List.of(), alarms.hints(Watching.watched(price("99", "110"))), "how near a wish is says the wish");
    }

    @Test void everyListShowsTheSame() {
        book.write(value, "Notiz", book.wish(value, d("98.5")), false);
        WatchlistEntry elsewhere = new WatchlistEntry("Demo Corp.", new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Xetra", "EUR", null), "Gruppe",
                ISIN.toLowerCase(java.util.Locale.ROOT), "");
        assertEquals(own(), book.of(elsewhere));
        assertEquals(Personal.NOTHING, book.of(new WatchlistEntry("Demo Other", elsewhere.listing(), "", "XX0000000001", "")));
    }

    @Test void anAlarmOnlyGoesWithAPriceInTheSameCurrency() {
        book.write(value, "", book.wish(value, d("98.5")), false);
        Listing xetra = new Listing(new ListingId("DEMO.ETR"), "DEMO", "ETR", "Xetra", "EUR", null);
        Watched elsewhere = Watched.of(new WatchlistEntry("Demo Corp", xetra, "", ISIN, ""), null).noted(own());
        assertEquals("Der Wunschkurs steht in $, dieser Eintrag rechnet in €.",
                assertThrows(IllegalArgumentException.class, () -> book.alarm(elsewhere, true)).getMessage());
        assertEquals(List.of(), alarms());
        book.alarm(value, true);
        book.write(elsewhere, "Auch in Xetra", own().wish(), true);
        assertEquals(1, alarms().size(), "what stays as it is can be written from anywhere");
        assertEquals("Auch in Xetra", own().note());
    }

    /** Wednesday evening, until the test lets time pass. */
    private static final class Time extends Clock {
        private Instant now = EVENING.toInstant();

        void pass(long seconds) {
            now = now.plusSeconds(seconds);
        }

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
        private Consumer<MarketDataSnapshot> listener = snapshot -> { };

        void quote(MarketDataSnapshot price) {
            listener.accept(price);
        }

        @Override public Subscription quotes(Listing listing, Consumer<MarketDataSnapshot> onQuote, Consumer<Throwable> onError) {
            listener = onQuote;
            return () -> { };
        }

        @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
            return new HistoricalDataSnapshot(listing, request.period(), List.of(), null, null);
        }

        @Override public Optional<Listing> venue(Instrument instrument) {
            return Optional.empty();
        }

        @Override public TradingCalendar calendar(Listing listing) {
            return TradingCalendar.weekdays(BERLIN, LocalTime.of(9, 0), LocalTime.of(22, 0), Set.of());
        }
    }
}
