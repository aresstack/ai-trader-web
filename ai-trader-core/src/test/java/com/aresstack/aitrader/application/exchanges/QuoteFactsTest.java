package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.briefing.PriceRange;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** What places a price, on invented quotes. Wednesday, the 14th of January 2026. */
class QuoteFactsTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final LocalDate TODAY = LocalDate.of(2026, 1, 14);
    private static final Listing XETRA = venue("ETR", "Demo Xetra"), BANK = venue("BANK", "Demo Bank");
    private static final Instrument SHARE = instrument("Aktie"), WARRANT = instrument("Optionsschein"), INDEX = instrument("Index");
    private static final PriceRange YEAR = new PriceRange(new BigDecimal("39.1"), LocalDate.of(2025, 4, 9), new BigDecimal("51.2"), LocalDate.of(2025, 11, 12), LocalDate.of(2025, 1, 14));

    @Test void aShareIsWorthWhatWasPaidLast() {
        QuoteFacts facts = of(SHARE, quote(XETRA, "realtime", "48.63", at(11, 30, 5)), false, new VenueHistory(Optional.of(YEAR), usual()), at(11, 30, 7));
        assertEquals(Optional.of(new BigDecimal("48.63")), facts.price());
        assertTrue(facts.traded());
        assertEquals("+1,25 %", QuoteText.signedPercent(facts.changePercent().orElseThrow()));
        assertEquals(new BigDecimal("0.60"), facts.change().orElseThrow());
        assertEquals(new QuoteFacts.Span("Heute", new BigDecimal("48.02"), new BigDecimal("48.90"), "Heute zwischen 48,02 € und 48,90 €. Eröffnet bei 48,20 €."), facts.day().orElseThrow());
        assertEquals(new QuoteFacts.Span("52 Wochen", new BigDecimal("39.1"), new BigDecimal("51.2"),
                "Am tiefsten 39,10 € am 09.04.25, am höchsten 51,20 € am 12.11.25. Gerade 5 % unter dem höchsten Kurs."), facts.year().orElseThrow());
        assertEquals("doppelt so viel wie üblich", facts.pace());
        assertEquals("Echtzeit · Kurs von 11:30:05", facts.age("realtime", at(11, 30, 7), BERLIN));
    }

    @Test void aNewHighWidensTheYear() {
        QuoteFacts facts = of(SHARE, quote(XETRA, "realtime", "52.00", at(11, 30, 5)), false, new VenueHistory(Optional.of(YEAR), Optional.empty()), at(11, 30, 7));
        assertEquals(new BigDecimal("52.00"), facts.day().orElseThrow().high(), "the last price is never outside of its own day");
        assertEquals(new BigDecimal("52.00"), facts.year().orElseThrow().high());
        assertTrue(facts.year().orElseThrow().words().endsWith("am höchsten 52,00 € am 14.01.26. So hoch wie nie in dieser Zeit."), facts.year().orElseThrow().words());
        assertEquals("", facts.pace(), "nothing to compare with");
    }

    @Test void beforeTheOpeningTheFiguresAreThoseOfTheDayBefore() {
        Instant evening = TODAY.minusDays(1).atTime(17, 35, 12).atZone(BERLIN).toInstant();
        QuoteFacts facts = of(SHARE, quote(XETRA, "realtime", "48.63", evening), false, new VenueHistory(Optional.of(YEAR), usual()), at(8, 10, 0));
        assertEquals("Gestern", facts.day().orElseThrow().name());
        assertEquals("viel weniger als üblich", facts.pace(), "measured by a whole day, because that day is over");
        assertEquals("Kurs von gestern, 17:35", facts.age("realtime", at(8, 10, 0), BERLIN));
        assertEquals("Kurs von Dienstag, 17:35", facts.age("realtime", at(8, 10, 0).plus(Duration.ofDays(5)), BERLIN));
        assertEquals("Kurs vom 13.01., 17:35", facts.age("realtime", at(8, 10, 0).plus(Duration.ofDays(6)), BERLIN));
    }

    @Test void aWarrantIsWorthWhatItsSaleBrings() {
        MarketDataSnapshot quote = new MarketDataSnapshot(BANK, "realtime", Optional.of(new Quote(new BigDecimal("1.41"), BigDecimal.TEN, TODAY.minusDays(5).atTime(10, 0).atZone(BERLIN).toInstant())),
                Optional.of(new Quote(new BigDecimal("1.22"), BigDecimal.TEN, at(11, 30, 0))), Optional.of(new Quote(new BigDecimal("1.24"), BigDecimal.TEN, at(11, 30, 0))),
                Optional.of(new BigDecimal("1.26")), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), at(11, 30, 0));
        PriceRange young = new PriceRange(new BigDecimal("0.80"), LocalDate.of(2025, 11, 20), new BigDecimal("1.90"), LocalDate.of(2025, 12, 1), LocalDate.of(2025, 11, 3));
        QuoteFacts facts = of(WARRANT, quote, true, new VenueHistory(Optional.of(young), Optional.empty()), at(11, 30, 7));
        assertEquals(Optional.of(new BigDecimal("1.22")), facts.price(), "the last trade is five days old");
        assertFalse(facts.traded());
        assertEquals("−3,17 %", QuoteText.signedPercent(facts.changePercent().orElseThrow()));
        assertEquals("Seit 03.11.25", facts.year().orElseThrow().name());
        assertTrue(facts.day().isEmpty() && facts.pieces().isEmpty());
        assertEquals("verzögert · Kurs von 11:30:00", facts.age("DLY", at(11, 30, 7), BERLIN));
    }

    @Test void anIndexHasPointsAndNoCurrency() {
        QuoteFacts facts = of(INDEX, quote(XETRA, "realtime", "48.63", at(11, 30, 5)), false, VenueHistory.NONE, at(11, 30, 7));
        assertEquals("Heute zwischen 48,02 und 48,90. Eröffnet bei 48,20.", facts.day().orElseThrow().words());
        assertTrue(facts.year().isEmpty());
    }

    private static QuoteFacts of(Instrument instrument, MarketDataSnapshot quote, boolean product, VenueHistory history, Instant now) {
        return QuoteFacts.of(instrument, quote, product, history, now, BERLIN);
    }

    private static MarketDataSnapshot quote(Listing venue, String quality, String last, Instant at) {
        return new MarketDataSnapshot(venue, quality, Optional.of(new Quote(new BigDecimal(last), BigDecimal.TEN, at)), Optional.empty(), Optional.empty(),
                Optional.of(new BigDecimal("48.03")), Optional.of(new BigDecimal("48.20")), Optional.of(new BigDecimal("48.90")), Optional.of(new BigDecimal("48.02")),
                Optional.of(new BigDecimal(500)), at);
    }

    /** A hundred pieces an hour from nine to six, a thousand in the last one. */
    private static Optional<UsualVolume> usual() {
        List<Candle> candles = new ArrayList<>();
        for (int back = 10; back > 0; back--) {
            for (int hour = 9; hour <= 17; hour++) {
                candles.add(new Candle(TODAY.minusDays(back).atTime(hour, 0).atZone(BERLIN).toInstant(), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, hour == 17 ? 1000 : 100));
            }
        }
        return UsualVolume.of(candles, AggregationPeriod.ONE_HOUR, BERLIN, TODAY);
    }

    private static Instant at(int hour, int minute, int second) {
        return TODAY.atTime(LocalTime.of(hour, minute, second)).atZone(BERLIN).toInstant();
    }

    private static Listing venue(String exchange, String name) {
        return new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, name, "EUR", null);
    }

    private static Instrument instrument(String type) {
        return new Instrument("DEMO", "Demo AG", "Demo Xetra", "EUR", "", "", null, List.of("ETR"), "", type, "");
    }
}
