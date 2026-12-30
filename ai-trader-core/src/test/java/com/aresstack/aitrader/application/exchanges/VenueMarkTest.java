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

/** What a list of venues says beside each name, on invented quotes. Wednesday, the 14th of January 2026, eleven o'clock. */
class VenueMarkTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2026-01-14T10:00:00Z"), NIGHT = Instant.parse("2026-01-14T21:20:00Z");
    private static final Instrument SHARE = new Instrument("DEMO", "Demo AG", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", "Aktie"),
            WARRANT = new Instrument("DEMO-W", "Demo Call", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", "Optionsschein", "Musterbank AG");
    private static final Listing XETRA = venue(SHARE, "ETR", "Xetra"), PARTNER = venue(SHARE, "LT", "Musterbank"), ISSUER = venue(WARRANT, "X17", "Musterbank"),
            BOARD = venue(WARRANT, "STU", "Stuttgart");

    @Test void aShareSaysHowMuchIsTradedThere() {
        VenueMark mark = mark(SHARE, snapshot(XETRA, "realtime", "50.00", "49.99", "50.01", "49567", NOW), NOW);
        assertEquals("49.567 Stück", mark.words());
        assertTrue(mark.usable());
        assertEquals("1,2 Mio. Stück", mark(SHARE, snapshot(XETRA, "realtime", "50.00", "49.99", "50.01", "1234567", NOW), NOW).words());
        assertEquals("Spanne 6 Cent", mark(SHARE, snapshot(PARTNER, "realtime", null, "49.97", "50.03", null, NOW), NOW).words(), "nobody counts what a bank sells itself");
    }

    @Test void aWarrantSaysHowFarBidAndAskLieApart() {
        assertEquals("Spanne 2 Cent", mark(WARRANT, snapshot(ISSUER, "realtime", "2.17", "2.17", "2.19", null, NOW), NOW).words());
        assertEquals("Spanne 5 Cent", mark(WARRANT, snapshot(BOARD, "realtime", "2.10", "2.15", "2.20", "400", NOW), NOW).words(), "a few pieces at an exchange are nothing to go by");
        assertEquals("kauft nur zurück", mark(WARRANT, snapshot(ISSUER, "realtime", "2.17", "2.17", null, null, NOW), NOW).words());
        assertEquals("kein Verkäufer", mark(WARRANT, snapshot(BOARD, "realtime", "2.17", "2.17", null, null, NOW), NOW).words());
    }

    @Test void aVenueWithoutAGoodPriceSaysWhy() {
        VenueMark closed = mark(SHARE, snapshot(XETRA, "realtime", "50.00", "49.99", "50.01", "49567", NOW.plusSeconds(23_700)), NIGHT);
        assertEquals("geschlossen", closed.words());
        assertFalse(closed.usable());
        VenueMark quiet = mark(SHARE, snapshot(XETRA, "realtime", "50.00", "49.99", "50.01", "120", NOW.minusSeconds(3600)), NOW);
        assertEquals("lange kein Handel", quiet.words());
        assertFalse(quiet.usable());
        assertEquals("stellt keine Kurse", mark(WARRANT, snapshot(ISSUER, "realtime", "2.17", "2.17", "2.19", null, NOW.minusSeconds(3600)), NOW).words());
        VenueMark late = mark(SHARE, snapshot(XETRA, "delayed", "50.00", "49.99", "50.01", "49567", NOW.minusSeconds(600)), NOW);
        assertEquals("kommt verzögert", late.words());
        assertTrue(late.usable());
        VenueMark none = mark(SHARE, snapshot(XETRA, "realtime", null, null, null, null, NOW), NOW);
        assertEquals("kein Kurs", none.words());
        assertFalse(none.usable());
        VenueQuote failed = new VenueQuote(XETRA, Optional.empty(), Freshness.FAILED, Optional.of("Keine Berechtigung für diesen Platz."));
        assertEquals("nicht erreichbar", VenueMark.of(failed, ProductLink.itself(SHARE), NOW, BERLIN).words());
        assertEquals("lädt …", VenueMark.of(VenueQuote.waiting(XETRA), ProductLink.itself(SHARE), NOW, BERLIN).words());
    }

    private static VenueMark mark(Instrument instrument, MarketDataSnapshot snapshot, Instant now) {
        ProductLink link = ProductLink.itself(instrument);
        return VenueMark.of(VenueQuote.of(snapshot.listing(), snapshot, now), instrument == WARRANT ? link.decided(SHARE) : link, now, BERLIN);
    }

    private static MarketDataSnapshot snapshot(Listing venue, String quality, String last, String bid, String ask, String pieces, Instant at) {
        return new MarketDataSnapshot(venue, quality, quote(last, at), quote(bid, at), quote(ask, at), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.ofNullable(pieces).map(BigDecimal::new), at);
    }

    private static Optional<Quote> quote(String price, Instant at) {
        return Optional.ofNullable(price).map(value -> new Quote(new BigDecimal(value), BigDecimal.TEN, at));
    }

    private static Listing venue(Instrument of, String exchange, String name) {
        return new Listing(new ListingId(of.id() + "." + exchange), of.id(), exchange, name, "EUR", BigDecimal.ONE);
    }
}
