package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.OrderDraft.Side;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** What the comparison says in words, and what a closed home exchange means for the spread, with invented numbers. */
class VenueTextTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** A Wednesday: New York opens at 15:30 here. */
    private static final Instant MORNING = Instant.parse("2026-01-14T10:00:00Z"), AFTERNOON = Instant.parse("2026-01-14T15:00:00Z"),
            EVENING = Instant.parse("2026-01-14T18:00:00Z");
    private static final Instrument WARRANT = new Instrument("DEMO-W", "Demo Call", "", "EUR", "", "DEMOW1", BigDecimal.ONE, List.of(), "",
            "Optionsschein", "Musterbank AG");
    private static final Listing PARTNER = venue("X17", "Musterbank", "EUR"), STUTTGART = venue("STU", "Stuttgart", "EUR"), XETRA = venue("ETR", "Xetra", "EUR"),
            NEW_YORK = venue("NYSE", "NYSE", "USD");

    private static Listing venue(String exchange, String name, String currency) {
        return new Listing(new ListingId("DEMO-W." + exchange), "DEMO-W", exchange, name, currency, BigDecimal.ONE);
    }

    private static VenueQuote quote(Listing listing, String bid, String ask, String size, Instant now) {
        BigDecimal pieces = new BigDecimal(size);
        return new VenueQuote(listing, Optional.of(new MarketDataSnapshot(listing, "realtime", Optional.empty(), Optional.of(new Quote(new BigDecimal(bid), pieces, now)),
                Optional.of(new Quote(new BigDecimal(ask), pieces, now)), null, null, null, null, null, now)), Freshness.WAITING, Optional.empty())
                .at(now, Duration.ofMinutes(15));
    }

    private static VenueOffer offer(String quantity, Instant now, VenueQuote... rows) {
        return new VenueOffers(CostPlanning.unavailable("kein Tarif"), CurrencyRates.none()).compare(new ExchangeBoard(WARRANT, List.of(rows), now),
                VenueOffers.Order.of(WARRANT, Side.BUY, new BigDecimal(quantity))).rows().getFirst();
    }

    private static Instrument share(String isin) {
        return new Instrument("DEMO-S", "Demo", "", "", isin, "", BigDecimal.ONE, List.of(), "", "Aktie");
    }

    @Test void theHomeExchangeFollowsTheIsinAndElseTheVenues() {
        assertEquals("New York", HomeExchange.of(share("US0000000000"), List.of(), MORNING).orElseThrow().name());
        assertEquals("Xetra", HomeExchange.of(share("DE0000000000"), List.of(NEW_YORK), MORNING).orElseThrow().name());
        assertEquals("New York", HomeExchange.of(share("IE0000000000"), List.of(XETRA, NEW_YORK), MORNING).orElseThrow().name(), "at home on an island, traded in New York");
        assertEquals("Amsterdam", HomeExchange.of(share("NL0000000000"), List.of(XETRA), MORNING).orElseThrow().name());
        assertEquals("Xetra", HomeExchange.of(share(""), List.of(STUTTGART, XETRA), MORNING).orElseThrow().name());
        assertTrue(HomeExchange.of(share(""), List.of(STUTTGART), MORNING).isEmpty());
        assertTrue(HomeExchange.of(share("US0000000000"), List.of(), MORNING).orElseThrow().closed());
        assertFalse(HomeExchange.of(share("US0000000000"), List.of(), AFTERNOON).orElseThrow().closed());
    }

    @Test void beforeTheHomeExchangeOpensTheSpreadIsSaidToBeWider() {
        HomeExchange home = HomeExchange.of(share("US0000000000"), List.of(), MORNING).orElseThrow();
        SpreadMemory memory = SpreadMemory.fresh();
        VenueOffer morning = offer("100", MORNING, quote(PARTNER, "3.78", "3.87", "10000", MORNING));
        assertEquals(Optional.of("New York öffnet erst um 15:30. Bis dahin ist die Spanne meist größer."),
                VenueText.withoutHome(home, morning, memory, MORNING, BERLIN));

        // Measured on an afternoon with New York open, the difference is known.
        for (int k = 0; k < 10; k++) {
            VenueQuote open = quote(PARTNER, "3.90", "3.94", "10000", AFTERNOON.plusSeconds(20L * k));
            memory.observe(PARTNER, true, open.bid().orElseThrow(), open.ask().orElseThrow(), AFTERNOON.plusSeconds(20L * k));
        }
        assertEquals(1.0204, memory.usual(PARTNER.id(), true).orElseThrow().doubleValue(), 0.0001);
        assertTrue(memory.usual(PARTNER.id(), false).isEmpty());
        assertEquals(Optional.of("New York öffnet erst um 15:30. Bis dahin ist die Spanne größer: 9 Cent statt sonst 4 Cent."),
                VenueText.withoutHome(home, morning, memory, MORNING, BERLIN));
        // Nothing to say when the issuer quotes as closely as ever, or when New York trades.
        assertTrue(VenueText.withoutHome(home, offer("100", MORNING, quote(PARTNER, "3.80", "3.84", "10000", MORNING)), memory, MORNING, BERLIN).isEmpty());
        HomeExchange running = HomeExchange.of(share("US0000000000"), List.of(), AFTERNOON).orElseThrow();
        assertTrue(VenueText.withoutHome(running, offer("100", AFTERNOON, quote(PARTNER, "3.78", "3.87", "10000", AFTERNOON)), memory, AFTERNOON, BERLIN).isEmpty());

        HomeExchange xetra = HomeExchange.of(share("DE0000000000"), List.of(), EVENING).orElseThrow();
        assertEquals(Optional.of("Xetra hat geschlossen. Solange ist die Spanne meist größer."),
                VenueText.withoutHome(xetra, offer("100", EVENING, quote(STUTTGART, "3.78", "3.87", "10000", EVENING)), memory, EVENING, BERLIN));
    }

    @Test void aFewPricesAreNoUsualSpreadAndTheyAreKeptByDay() {
        List<SpreadMemory.Kept> written = new ArrayList<>();
        SpreadMemory memory = new SpreadMemory(new SpreadMemory.Store() {
            @Override public List<SpreadMemory.Kept> load() { return List.of(); }
            @Override public void save(List<SpreadMemory.Kept> kept) { written.clear(); written.addAll(kept); }
        }, Runnable::run);
        VenueQuote quote = quote(PARTNER, "3.90", "3.94", "10000", AFTERNOON);
        for (int k = 0; k < 4; k++) memory.observe(PARTNER, true, quote.bid().orElseThrow(), quote.ask().orElseThrow(), AFTERNOON.plusSeconds(40L * k));
        assertTrue(memory.usual(PARTNER.id(), true).isEmpty());
        memory.observe(PARTNER, true, quote.bid().orElseThrow(), quote.ask().orElseThrow(), AFTERNOON.plusSeconds(86_400));
        assertTrue(memory.usual(PARTNER.id(), true).isPresent());
        assertEquals(2, written.getFirst().open().size());
        assertEquals(1, written.getFirst().open().getLast().count());

        // What was kept is there again; what is not known may come from elsewhere.
        SpreadMemory again = new SpreadMemory(new SpreadMemory.Store() {
            @Override public List<SpreadMemory.Kept> load() { return written; }
            @Override public void save(List<SpreadMemory.Kept> kept) { }
        }, Runnable::run);
        assertEquals(memory.usual(PARTNER.id(), true), again.usual(PARTNER.id(), true));
        again.before(listing -> Optional.of(new BigDecimal("0.8")));
        assertEquals(Optional.of(new BigDecimal("0.8")), again.usual(STUTTGART.id(), true));
        assertTrue(again.usual(STUTTGART.id(), false).isEmpty());
    }

    @Test void whatStandsInTheWayIsSaidInAFewWords() {
        VenueOffer partly = offer("500", EVENING, quote(STUTTGART, "3.78", "3.87", "200", EVENING));
        assertEquals(Optional.of("zu diesem Kurs liegen dort nur 200 Stück"), VenueText.caution(partly, true, EVENING, BERLIN));
        Instant night = Instant.parse("2026-01-14T21:20:00Z");
        VenueOffer closed = offer("500", night, new VenueQuote(STUTTGART, quote(STUTTGART, "3.78", "3.87", "2000", Instant.parse("2026-01-14T20:59:00Z")).snapshot(),
                Freshness.WAITING, Optional.empty()).at(night, Duration.ofMinutes(15)));
        assertEquals(Optional.of("geschlossen, öffnet Do. 07:30"), VenueText.caution(closed, true, night, BERLIN));
        assertEquals(Optional.of("geschlossen, öffnet um 09:00"), VenueText.caution(offer("5", Instant.parse("2026-01-14T07:00:00Z"),
                quote(XETRA, "3.78", "3.87", "200", Instant.parse("2026-01-14T07:00:00Z"))), true, Instant.parse("2026-01-14T07:00:00Z"), BERLIN));
        assertEquals(Optional.of("dort warten gerade nur Aufträge ohne Limit"),
                VenueText.caution(offer("5", EVENING, quote(XETRA, "0", "0", "200", EVENING)), true, EVENING, BERLIN));
        assertEquals(Optional.of("9 Cent (2,35 %)"), VenueText.spread(partly.quote()));
        assertEquals(Optional.of("1.935,00 €"), VenueText.amount(partly));
        assertTrue(VenueText.fee(partly, true).isEmpty(), "an unknown fee is not called free");
    }
}
