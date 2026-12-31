package com.aresstack.aitrader.application.venue;

import com.aresstack.aitrader.application.defaults.Defaults;
import com.aresstack.aitrader.application.defaults.SelectionPolicy;
import com.aresstack.aitrader.application.port.SelectionPolicyStore;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.*;

/** Asking the venues, and what the program makes of it when a security is opened. */
class LiquidVenuesTest {
    private static final Instrument SHARE = instrument("US-SHARE", "Aktie"), WARRANT = instrument("WARRANT", "Optionsschein");
    private static final Listing NASDAQ = venue(SHARE, "NAS", "Nasdaq", "USD"), XETRA = venue(SHARE, "XTR", "Xetra", "EUR"), TRADEGATE = venue(SHARE, "TDG", "Tradegate", "EUR"),
            FRANKFURT = venue(SHARE, "FRA", "Frankfurt", "EUR"), STUTTGART = venue(WARRANT, "STG", "Stuttgart", "EUR"), ISSUER = venue(WARRANT, "EMI", "Morgan Stanley", "EUR");
    private static final List<Listing> SHARE_VENUES = List.of(FRANKFURT, XETRA, NASDAQ, TRADEGATE);

    private Instant now = Instant.parse("2026-03-03T10:00:00Z");
    private final Map<String, List<Candle>> candles = new HashMap<>();
    private final Map<String, MarketDataSnapshot> quotes = new HashMap<>();
    private final List<String> asked = Collections.synchronizedList(new ArrayList<>());
    private final LiquidVenues venues = new LiquidVenues((listing, request) -> {
        asked.add(listing.exchangeId());
        return Optional.ofNullable(candles.get(listing.exchangeId())).orElseThrow(() -> new IllegalStateException("no candles"));
    }, listing -> {
        asked.add(listing.exchangeId() + " price");
        return Optional.ofNullable(quotes.get(listing.exchangeId())).orElseThrow(() -> new IllegalStateException("no price"));
    }, new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("UTC"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }, Duration.ofSeconds(10));

    private static Instrument instrument(String id, String type) {
        return new Instrument(id, "Demo", "", "", "", "", null, List.of(), "", type, "");
    }

    private static Listing venue(Instrument instrument, String exchange, String name, String currency) {
        return new Listing(new ListingId(instrument.id() + "." + exchange), instrument.id(), exchange, name, currency, null);
    }

    private static Candle day(String date, long volume) {
        return new Candle(Instant.parse(date + "T12:00:00Z"), BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, BigDecimal.TEN, volume);
    }

    private void quote(Listing listing, String bid, String ask, Instant at) {
        quotes.put(listing.exchangeId(), new MarketDataSnapshot(listing, "realtime", Optional.empty(), Optional.of(new Quote(new BigDecimal(bid), BigDecimal.ONE, at)),
                Optional.of(new Quote(new BigDecimal(ask), BigDecimal.ONE, at)), null, null, null, null, null, at));
    }

    private void shareTrades() {
        candles.put("NAS", List.of(day("2026-03-02", 5_000_000)));
        // Today's pieces and those of a month ago say nothing about the days compared.
        candles.put("XTR", List.of(day("2026-01-10", 90_000_000), day("2026-03-02", 900), day("2026-03-03", 90_000_000)));
        candles.put("TDG", List.of(day("2026-02-27", 1_000), day("2026-03-02", 7_000)));
        candles.put("FRA", List.of(day("2026-03-02", 100)));
    }

    private Defaults defaults(SelectionPolicy policy) {
        return new Defaults(new SelectionPolicyStore() {
            @Override public Optional<SelectionPolicy> load() { return Optional.empty(); }
            @Override public void save(SelectionPolicy saved) { }
        }, policy, venues);
    }

    @Test void anAmericanShareOpensInNewYorkAndItsOrderBeginsInEuros() {
        shareTrades();
        Defaults defaults = defaults(SelectionPolicy.defaults("FRA"));
        assertEquals(NASDAQ, defaults.preselectChartListing(SHARE, SHARE_VENUES).orElseThrow());
        assertEquals(NASDAQ, defaults.chooseOpened(SHARE, SHARE_VENUES).orElseThrow());
        assertEquals(TRADEGATE, defaults.chooseForOrder(SHARE, SHARE_VENUES).orElseThrow(), "neither Xetra nor Frankfurt by their name");
        assertEquals(2, defaults.compared(SHARE).size());
    }

    @Test void whatTheUserChoseComesFirstAndNobodyIsAsked() {
        shareTrades();
        Defaults defaults = defaults(SelectionPolicy.defaults("FRA"));
        defaults.rememberManualChoice(SHARE.id(), "XTR");
        assertEquals(XETRA, defaults.preselectChartListing(SHARE, SHARE_VENUES).orElseThrow());
        assertEquals(XETRA, defaults.chooseOpened(SHARE, SHARE_VENUES).orElseThrow());
        assertEquals(FRANKFURT, defaults(SelectionPolicy.defaults("FRA").withPreferredExchange("FRA")).preselectChartListing(SHARE, SHARE_VENUES).orElseThrow());
        assertTrue(defaults(SelectionPolicy.defaults("FRA").withChartVenuePreselection(false, null)).preselectChartListing(SHARE, SHARE_VENUES).isEmpty());
        assertEquals(List.of(), asked);
    }

    @Test void theAnswerStaysForTheDay() {
        shareTrades();
        assertEquals(NASDAQ, venues.best(SHARE, SHARE_VENUES).orElseThrow().listing());
        int questions = asked.size();
        candles.put("XTR", List.of(day("2026-03-02", 9_000_000)));
        now = now.plus(Duration.ofHours(8));
        assertEquals(NASDAQ, venues.best(SHARE, SHARE_VENUES).orElseThrow().listing(), "no window changes its venue while prices come in");
        assertEquals(questions, asked.size());
        now = now.plus(Duration.ofHours(16));
        assertEquals(XETRA, venues.best(SHARE, SHARE_VENUES).orElseThrow().listing());
    }

    @Test void aWarrantOpensAtItsIssuerAndNeverAtAVenueOfItsShare() {
        quote(ISSUER, "1.20", "1.28", now);
        quote(STUTTGART, "1.21", "1.27", now);
        assertEquals(ISSUER, venues.best(WARRANT, List.of(NASDAQ, XETRA, STUTTGART, ISSUER)).orElseThrow().listing());
        assertFalse(asked.contains("NAS price"), "venues of another security are not even asked");
        Defaults rules = defaults(SelectionPolicy.defaults("FRA"));
        assertEquals(ISSUER, rules.choose(WARRANT, List.of(STUTTGART, ISSUER)).orElseThrow(), "also in lists that ask nobody");
    }

    @Test void anIssuerWithAnOldPriceGivesWay() {
        quote(ISSUER, "1.20", "1.28", now.minus(Duration.ofHours(3)));
        quote(STUTTGART, "1.21", "1.27", now);
        assertEquals(STUTTGART, venues.best(WARRANT, List.of(STUTTGART, ISSUER)).orElseThrow().listing());
    }

    @Test void silentVenuesLeaveTheChoiceToTheRulesAndAreAskedAgain() {
        assertTrue(venues.best(SHARE, SHARE_VENUES).isEmpty());
        assertEquals(FRANKFURT, defaults(SelectionPolicy.defaults("FRA")).chooseOpened(SHARE, SHARE_VENUES).orElseThrow());
        shareTrades();
        now = now.plus(Duration.ofMinutes(6));
        assertEquals(NASDAQ, venues.best(SHARE, SHARE_VENUES).orElseThrow().listing());
    }

    @Test void aSlowVenueHoldsNobodyUp() {
        CountDownLatch never = new CountDownLatch(1);
        LiquidVenues slow = new LiquidVenues((listing, request) -> {
            if (listing.equals(NASDAQ)) try {
                never.await();
            } catch (InterruptedException ended) {
                throw new IllegalStateException(ended);
            }
            return List.of(day("2026-03-02", listing.equals(XETRA) ? 900 : 10));
        }, listing -> null, Clock.fixed(now, ZoneId.of("UTC")), Duration.ofMillis(300));
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> assertEquals(XETRA, slow.best(SHARE, SHARE_VENUES).orElseThrow().listing()));
        never.countDown();
    }

    @Test void theListSaysWhatIsMissing() {
        Instrument named = new Instrument(WARRANT.id(), "Demo", "", "", "", "", null, List.of("STG", "EMI"), "", "Optionsschein", "");
        assertEquals(List.of("EMI: gerade keine Angaben"), VenueGaps.of(named, List.of(STUTTGART)));
        assertEquals(List.of(), VenueGaps.of(named, List.of(STUTTGART, ISSUER)));
        assertEquals(List.of("Emittent: Deine Bank liefert keinen Kurs"), VenueGaps.of(WARRANT, List.of(STUTTGART)));
        assertEquals(List.of(), VenueGaps.of(SHARE, List.of(XETRA)));
        assertEquals(List.of(), VenueGaps.of(named, List.of()), "not loaded yet");
    }
}
