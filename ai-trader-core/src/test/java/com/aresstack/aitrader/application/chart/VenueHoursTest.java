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

    @Test void aVenueNobodyKnowsTradesEveryDay() {
        VenueHours hours = VenueHours.of(GERMAN, listing("ZZZ", "Irgendwo"));
        assertFalse(hours.known());
        Instant sunday = at("2026-12-13T12:00:00Z");
        assertEquals(sunday.atZone(hours.zone()).toLocalDate(), hours.dayAt(sunday));
        assertTrue(hours.running(sunday));
        assertEquals(Optional.empty(), hours.nextOpening(sunday));
        assertEquals(Phase.REGULAR, hours.phase(sunday));
    }
}
