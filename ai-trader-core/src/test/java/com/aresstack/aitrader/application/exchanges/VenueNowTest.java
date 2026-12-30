package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.product.ProductLink;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Whether somebody quotes a security at one venue now, in a sentence, with invented numbers. */
class VenueNowTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday: Xetra trades, New York opens at 15:30 here. */
    private static final Instant MORNING = Instant.parse("2026-01-14T10:00:00Z"), NIGHT = Instant.parse("2026-01-14T21:20:00Z");
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call", "", "EUR", "", "DEMOW1", BigDecimal.ONE, List.of(), "",
            "Optionsschein", "Musterbank AG"),
            AMERICAN = new Instrument("DEMO-S", "Demo Corp", "", "USD", "US0000000000", "", BigDecimal.ONE, List.of(), "", "Aktie");
    private static final Listing ISSUER = venue("X17", "Musterbank"), STUTTGART = venue("STU", "Stuttgart"), XETRA = venue("ETR", "Xetra");

    private static Listing venue(String exchange, String name) {
        return new Listing(new ListingId("DEMO-W." + exchange), "DEMO-W", exchange, name, "EUR", BigDecimal.ONE);
    }

    private static VenueNow now(Listing listing, Instrument instrument, String bid, String ask, Instant made, Instant now) {
        Optional<Quote> geld = bid == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(bid), BigDecimal.TEN, made));
        Optional<Quote> brief = ask == null ? Optional.empty() : Optional.of(new Quote(new BigDecimal(ask), BigDecimal.TEN, made));
        MarketDataSnapshot snapshot = new MarketDataSnapshot(listing, "realtime", Optional.of(new Quote(BigDecimal.ONE, BigDecimal.ONE, made)), geld, brief, null, null,
                null, null, null, made);
        ProductLink link = ProductLink.itself(instrument);
        return VenueNow.of(VenueQuote.of(listing, snapshot, now), instrument == WARRANT ? link.decided(AMERICAN) : link, SpreadMemory.fresh(), now, BERLIN);
    }

    @Test void theIssuerOfAWarrantQuotesPausesOrOnlyTakesBack() {
        VenueNow quoting = now(ISSUER, WARRANT, "3.80", "3.87", MORNING, MORNING);
        assertTrue(quoting.direct());
        assertTrue(quoting.quoting());
        assertEquals("Der Emittent stellt gerade Kurse.", quoting.words());
        assertEquals("New York öffnet erst um 15:30. Bis dahin ist die Spanne meist größer.", quoting.hint());
        assertEquals("Der Emittent kauft gerade nur zurück.", now(ISSUER, WARRANT, "3.80", null, MORNING, MORNING).words());
        assertEquals("Der Emittent kauft gerade nur zurück.", now(ISSUER, WARRANT, "3.80", "0", MORNING, MORNING).words(), "a price of zero is none");
        assertEquals("Der Emittent stellt gerade keine Kurse.", now(ISSUER, WARRANT, null, null, MORNING, MORNING).words());
        VenueNow old = now(ISSUER, WARRANT, "3.80", "3.87", MORNING.minusSeconds(3600), MORNING);
        assertFalse(old.quoting());
        assertEquals("Der Emittent stellt gerade keine Kurse.", old.words());
        assertEquals("", old.hint(), "the spread of an old price says nothing");
    }

    @Test void anExchangeHasHours() {
        VenueNow open = now(STUTTGART, WARRANT, "3.80", "3.87", MORNING, MORNING);
        assertFalse(open.direct());
        assertEquals("Geöffnet bis 22:00.", open.words());
        VenueNow closed = now(XETRA, AMERICAN, "3.80", "3.87", MORNING, NIGHT);
        assertFalse(closed.quoting());
        assertEquals("Geschlossen, öffnet morgen um 09:00.", closed.words());
        assertEquals("Gerade bietet hier niemand etwas an.", now(XETRA, AMERICAN, "3.80", null, MORNING, MORNING).words());
        assertEquals("Gerade kommen hier keine neuen Kurse.", now(XETRA, AMERICAN, "3.80", "3.87", MORNING.minusSeconds(3600), MORNING).words());
        assertEquals("Musterbank stellt gerade Kurse.", now(ISSUER, AMERICAN, "3.80", "3.87", MORNING, MORNING).words());
        assertEquals("", VenueNow.of(VenueQuote.of(XETRA, null, MORNING), ProductLink.itself(AMERICAN), SpreadMemory.fresh(), MORNING, BERLIN).words());
    }
}
