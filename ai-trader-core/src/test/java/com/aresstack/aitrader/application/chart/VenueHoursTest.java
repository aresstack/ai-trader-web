package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.chart.VenueHours.Phase;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VenueHoursTest {
    private static final Instrument GERMAN = share("DE0000000001");
    private static final Instrument AMERICAN = share("US0000000001");

    static Instrument share(String isin) {
        return new Instrument("DEMO", "Demo AG", "", "EUR", isin, "DEMO01", BigDecimal.ONE, List.of(), "", "Aktie");
    }

    static Listing listing(String exchange, String venue) {
        return new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, venue, "EUR", BigDecimal.ONE);
    }

    static Instant at(String text) {
        return Instant.parse(text);
    }

    @Test void atFourInTheMorningAnAmericanShareStillShowsTheDayThatJustEnded() {
        VenueHours hours = VenueHours.of(AMERICAN, listing("NYS", "NYSE"));
        assertEquals(ZoneId.of("America/New_York"), hours.zone());
        // 4:00 in Berlin on the 30th is 22:00 in New York on the 29th.
        Instant night = at("2026-12-30T03:00:00Z");
        assertEquals(LocalDate.of(2026, 12, 29), hours.dayAt(night));
        assertFalse(hours.running(night));
        assertEquals(Optional.of(at("2026-12-30T14:30:00Z")), hours.nextOpening(night));
        assertEquals(LocalDate.of(2026, 12, 29), hours.dayAt(at("2026-12-30T14:29:00Z")), "until the open the last day stays");
        assertEquals(LocalDate.of(2026, 12, 30), hours.dayAt(at("2026-12-30T14:30:00Z")));
        assertTrue(hours.running(at("2026-12-30T14:30:00Z")));
        assertEquals(Optional.empty(), hours.nextOpening(at("2026-12-30T15:00:00Z")));
    }

    @Test void aDayIsOverWithItsSessionOrWhenTheNextDateHasBegun() {
        LocalDate day = LocalDate.of(2026, 12, 29), next = day.plusDays(1);
        VenueHours xetra = VenueHours.of(GERMAN, listing("XTR", "Xetra"));
        assertFalse(xetra.over(day, at("2026-12-29T16:30:00Z")), "the closing auction belongs to it");
        assertTrue(xetra.over(day, at("2026-12-29T17:00:00Z")));
        assertTrue(xetra.over(day, at("2026-12-30T05:00:00Z")));
        assertFalse(xetra.over(next, at("2026-12-30T07:55:00Z")), "a price before the opening belongs to a day that is only just beginning");
        VenueHours unknown = VenueHours.unknown(ZoneId.of("Europe/Berlin"));
        assertFalse(unknown.over(day, at("2026-12-29T22:30:00Z")), "nobody knows when it closes");
        assertTrue(unknown.over(day, at("2026-12-29T23:00:00Z")));
        VenueHours currencies = VenueHours.of(null, listing("FX", "FX"));
        assertFalse(currencies.over(day, at("2026-12-29T21:59:00Z")));
        assertTrue(currencies.over(day, at("2026-12-29T22:00:00Z")), "17:00 in New York");
        assertTrue(currencies.over(LocalDate.of(2026, 12, 18), at("2026-12-19T12:00:00Z")), "Friday's day is over on Saturday");
    }

    @Test void weekendsAndHolidaysLeadBackToTheLastTradingDay() {
        VenueHours xetra = VenueHours.of(GERMAN, listing("XTR", "Xetra"));
        assertEquals(LocalDate.of(2026, 12, 11), xetra.dayAt(at("2026-12-13T12:00:00Z")), "Sunday");
        assertEquals(LocalDate.of(2026, 12, 23), xetra.dayAt(at("2026-12-25T12:00:00Z")), "no trading on the 24th and 25th");
        assertEquals(LocalDate.of(2026, 12, 23), xetra.dayAt(at("2026-12-28T07:30:00Z")), "Monday before the open");
        assertEquals(LocalDate.of(2026, 12, 28), xetra.dayAt(at("2026-12-28T08:00:00Z")));
        VenueHours tradegate = VenueHours.of(GERMAN, listing("TDG", "Tradegate"));
        assertEquals(LocalDate.of(2026, 12, 24), tradegate.dayAt(at("2026-12-26T12:00:00Z")));
        assertEquals(LocalDate.of(2026, 12, 14), tradegate.dayAt(at("2026-12-14T06:30:00Z")), "Tradegate opens before Xetra");
        assertEquals(Optional.of(at("2026-12-28T08:00:00Z")), xetra.nextOpening(at("2026-12-23T20:00:00Z")));
    }

    @Test void pricesOutsideTheHomeSessionAreToldApart() {
        VenueHours tradegate = VenueHours.of(GERMAN, listing("TDG", "Tradegate"));
        assertTrue(tradegate.phasesKnown());
        assertEquals(Phase.BEFORE_OPEN, tradegate.phase(at("2026-12-15T07:30:00Z")));
        assertEquals(Phase.REGULAR, tradegate.phase(at("2026-12-15T08:00:00Z")));
        assertEquals(Phase.REGULAR, tradegate.phase(at("2026-12-15T16:35:00Z")), "the closing auction belongs to the session");
        assertEquals(Phase.AFTER_CLOSE, tradegate.phase(at("2026-12-15T18:00:00Z")));
        assertEquals(Phase.HOME_CLOSED, tradegate.phase(at("2026-12-24T10:00:00Z")));

        VenueHours american = VenueHours.of(AMERICAN, listing("TDG", "Tradegate"));
        assertEquals(Phase.BEFORE_OPEN, american.phase(at("2026-12-15T12:00:00Z")));
        assertEquals(Phase.REGULAR, american.phase(at("2026-12-15T14:30:00Z")));

        VenueHours newYork = VenueHours.of(AMERICAN, listing("NNM", "Nasdaq"));
        assertEquals(Phase.BEFORE_OPEN, newYork.phase(at("2026-12-15T10:00:00Z")));
        assertEquals(Phase.AFTER_CLOSE, newYork.phase(at("2026-12-15T21:00:00Z")));
    }

    @Test void onlyASharesHomeSessionMatters() {
        Instrument certificate = new Instrument("DEMO", "Demo Call", "", "EUR", "DE0000000002", "", BigDecimal.ONE, List.of(), "", "Optionsschein");
        assertFalse(VenueHours.of(certificate, listing("STU", "Stuttgart")).phasesKnown());
        assertFalse(VenueHours.of(share(""), listing("FRA", "Frankfurt")).phasesKnown(), "without an ISIN the home exchange is not known");
        assertFalse(VenueHours.of(null, listing("TDG", "Tradegate")).phasesKnown());
    }

    @Test void anIndexFollowsTheExchangeOfItsCountry() {
        Instrument index = new Instrument("DEMO", "Demo 500", "", "PKT", "US0000000002", "", BigDecimal.ONE, List.of("IX"), "", "Index");
        VenueHours hours = VenueHours.of(index, listing("IX", "Index"));
        assertTrue(hours.known());
        assertEquals(LocalDate.of(2026, 12, 29), hours.dayAt(at("2026-12-30T03:00:00Z")));
        assertFalse(hours.phasesKnown(), "an index has no trading before the open");
        Instrument unknown = new Instrument("DEMO", "Demo-Index", "", "PKT", "XX0000000002", "", BigDecimal.ONE, List.of("IX"), "", "Index");
        assertFalse(VenueHours.of(unknown, listing("IX", "Index")).known());
    }

    @Test void xetraEndsEarlyOnTheLastTradingDayOfTheYear() {
        VenueHours xetra = VenueHours.of(GERMAN, listing("XTR", "Xetra"));
        assertEquals(at("2026-12-29T16:36:00Z"), xetra.endOf(LocalDate.of(2026, 12, 29)), "with the closing auction");
        assertEquals(at("2026-12-30T13:06:00Z"), xetra.endOf(LocalDate.of(2026, 12, 30)));
        assertFalse(xetra.running(at("2026-12-30T14:00:00Z")));
    }

    @Test void theDayOfACurrencyPairEndsAtFiveInNewYork() {
        Instrument pair = paper("EU0000000001", "Währung");
        VenueHours hours = VenueHours.of(pair, listing("FX", "FX"));
        assertTrue(hours.known());
        assertEquals(LocalDate.of(2026, 12, 29), hours.dateOf(at("2026-12-29T21:59:00Z")));
        assertEquals(LocalDate.of(2026, 12, 30), hours.dateOf(at("2026-12-29T22:00:00Z")), "23:00 in Germany begins the next day");
        assertEquals(LocalDate.of(2026, 7, 2), hours.dateOf(at("2026-07-01T21:00:00Z")), "also in summer");
        assertEquals(LocalDate.of(2026, 3, 18), hours.dateOf(at("2026-03-17T21:00:00Z")),
                "22:00 in Germany while only New York has changed the clocks");
        assertEquals(at("2026-12-29T22:00:00Z"), hours.startOf(LocalDate.of(2026, 12, 30)));
        assertEquals(at("2026-12-30T22:00:00Z"), hours.endOf(LocalDate.of(2026, 12, 30)));
        assertTrue(hours.running(at("2026-12-30T02:00:00Z")), "at night as well");
    }

    @Test void onTheWeekendACurrencyPairStaysAtFriday() {
        VenueHours hours = VenueHours.of(paper("EU0000000001", "Währung"), listing("FX", "FX"));
        LocalDate friday = LocalDate.of(2026, 12, 11);
        assertEquals(friday, hours.dayAt(at("2026-12-11T12:00:00Z")));
        assertEquals(friday, hours.dayAt(at("2026-12-11T23:00:00Z")), "after the end on Friday no new day begins");
        assertEquals(friday, hours.dayAt(at("2026-12-13T12:00:00Z")), "Sunday");
        assertFalse(hours.running(at("2026-12-13T12:00:00Z")));
        assertTrue(hours.settled(at("2026-12-13T12:00:00Z")), "Friday is complete");
        assertEquals(Optional.of(at("2026-12-13T22:00:00Z")), hours.nextOpening(at("2026-12-13T12:00:00Z")));
        assertEquals(LocalDate.of(2026, 12, 14), hours.dayAt(at("2026-12-13T22:00:00Z")), "Sunday evening is Monday");
        assertEquals(friday, hours.before(LocalDate.of(2026, 12, 14)));
    }

    @Test void aDayOfACryptoCurrencyBeginsAtMidnightUtcEveryDay() {
        VenueHours hours = VenueHours.of(paper("XC0000000001", "Kryptowährung"), listing("BTC", "Bitstamp Currencies"));
        assertEquals(LocalDate.of(2026, 12, 12), hours.dayAt(at("2026-12-12T23:59:00Z")), "a Saturday, 0:59 in Germany");
        assertEquals(LocalDate.of(2026, 12, 13), hours.dayAt(at("2026-12-13T00:00:00Z")));
        assertTrue(hours.running(at("2026-12-13T03:00:00Z")));
        assertEquals(LocalDate.of(2026, 12, 12), hours.before(LocalDate.of(2026, 12, 13)));
        assertEquals(Optional.empty(), hours.nextOpening(at("2026-12-13T03:00:00Z")));
    }

    @Test void aWarrantOnACurrencyHasTheDayOfItsExchange() {
        Instrument warrant = paper("DE0000000003", "Optionsschein");
        VenueHours hours = VenueHours.of(warrant, listing("STU", "Stuttgart"));
        assertEquals(ZoneId.of("Europe/Berlin"), hours.zone());
        assertEquals(LocalDate.of(2026, 12, 29), hours.dateOf(at("2026-12-29T22:30:00Z")));
        assertEquals(at("2026-12-29T21:00:00Z"), hours.endOf(LocalDate.of(2026, 12, 29)));
        assertFalse(hours.aroundTheClock());
    }

    @Test void theFirstPricesOfADayComeBeforeTheSession() {
        LocalDate day = LocalDate.of(2026, 12, 29);
        assertEquals(at("2026-12-29T08:30:00Z"), VenueHours.of(AMERICAN, listing("NYS", "NYSE")).firstPricesOf(day), "3:30 in New York");
        assertEquals(at("2026-12-29T06:00:00Z"), VenueHours.of(GERMAN, listing("TDG", "Tradegate")).firstPricesOf(day));
        assertEquals(at("2026-12-28T22:00:00Z"), VenueHours.of(null, listing("FX", "FX")).firstPricesOf(day));
        VenueHours unknown = VenueHours.unknown(ZoneId.of("Europe/Berlin"));
        assertEquals(at("2026-12-28T23:00:00Z"), unknown.firstPricesOf(day));
    }

    @Test void aNewDayNeedsAWhileUntilPricesCanBeExpected() {
        VenueHours tradegate = VenueHours.of(GERMAN, listing("TDG", "Tradegate"));
        assertTrue(tradegate.settled(at("2026-12-29T03:00:00Z")), "at night the last day is complete");
        assertFalse(tradegate.settled(at("2026-12-29T06:45:00Z")), "just opened");
        assertTrue(tradegate.settled(at("2026-12-29T07:30:00Z")));
        VenueHours unknown = VenueHours.unknown(ZoneId.of("Europe/Berlin"));
        assertFalse(unknown.settled(at("2026-12-29T03:00:00Z")));
        assertTrue(unknown.settled(at("2026-12-29T09:00:00Z")));
    }

    @Test void aVenueNobodyKnowsTradesFromMondayToFriday() {
        VenueHours hours = VenueHours.of(GERMAN, listing("ZZZ", "Irgendwo"));
        assertFalse(hours.known());
        Instant wednesday = at("2026-12-16T12:00:00Z");
        assertEquals(LocalDate.of(2026, 12, 16), hours.dayAt(wednesday));
        assertTrue(hours.running(wednesday));
        Instant sunday = at("2026-12-13T12:00:00Z");
        assertEquals(LocalDate.of(2026, 12, 11), hours.dayAt(sunday));
        assertEquals(LocalDate.of(2026, 12, 13), hours.dateOf(sunday), "a price on a Sunday has a day of its own");
        assertEquals(Optional.empty(), hours.nextOpening(sunday));
        assertEquals(Phase.REGULAR, hours.phase(sunday));
    }

    private static Instrument paper(String isin, String type) {
        return new Instrument("DEMO", "Demo", "", "EUR", isin, "", BigDecimal.ONE, List.of(), "", type);
    }
}
