package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.currency.ExchangeRate;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.UnderlyingId;
import com.aresstack.aitrader.domain.trading.marketdata.ConsolidatedPrice;
import com.aresstack.aitrader.domain.trading.marketdata.PriceCandidate;
import com.aresstack.aitrader.domain.trading.marketdata.PriceGrade;
import com.aresstack.aitrader.domain.trading.marketdata.PriceKind;
import com.aresstack.aitrader.domain.trading.marketdata.SourceRating;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Where a price comes from and whether it can be trusted, in sentences, on invented quotes. Wednesday, the 14th of January 2026, eleven o'clock. */
class PriceOriginTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOW = Instant.parse("2026-01-14T10:00:00Z"), NIGHT = Instant.parse("2026-01-14T21:20:00Z");
    private static final Instrument SHARE = instrument("DEMO", "Demo AG", "Aktie", ""), WARRANT = instrument("DEMO-W", "Demo Call", "Optionsschein", "Musterbank AG"),
            INDEX = instrument("DEMO", "Demo Index", "Index", "");
    private static final Listing XETRA = venue(SHARE, "ETR", "Xetra", "EUR"), STUTTGART = venue(SHARE, "STU", "Stuttgart", "EUR"), NEW_YORK = venue(SHARE, "NYSE", "New York", "USD"),
            ISSUER = venue(WARRANT, "X17", "Musterbank", "EUR"), BOARD = venue(WARRANT, "STU", "Stuttgart", "EUR");

    @Test void aFreshPriceThatTheOthersShare() {
        PriceOrigin origin = origin(ProductLink.itself(SHARE), XETRA, NOW, share(STUTTGART, "50.04", 300, NOW.minusSeconds(40)), share(XETRA, "50.00", 9000, NOW.minusSeconds(4)));
        assertEquals("Von der Börse, geliefert von comdirect. Zu diesem Preis wurde dort zuletzt gehandelt.", origin.from());
        assertEquals("Gerade eben, in Echtzeit.", origin.age());
        assertEquals("Ja, Stuttgart liegt 0,08 % daneben.", origin.agreement());
        assertFalse(origin.doubtful());
        assertEquals(List.of("Xetra", "Stuttgart"), origin.rows().stream().map(KnownPrice::source).toList(), "where the most is traded comes first");
        assertEquals("meister Handel heute", origin.rows().getFirst().remark());
        assertEquals("+0,08 %", QuoteText.signedPercent(origin.rows().getLast().away().orElseThrow()));
        assertTrue(origin.behind().isEmpty());
    }

    @Test void anOldPriceIsMeasuredByTheCurrentOnes() {
        PriceOrigin origin = origin(ProductLink.itself(SHARE), STUTTGART, NOW, share(STUTTGART, "50.00", 300, NOW.minusSeconds(3000)), share(XETRA, "50.70", 9000, NOW),
                foreign(NEW_YORK, "63.50", NOW));
        assertEquals("Vor 50 Minuten. Seitdem hat dort niemand gehandelt.", origin.age());
        assertEquals("Nein, er ist nicht mehr aktuell. Gerade sind es etwa 50,75 €, 1,50 % mehr.", origin.agreement());
        assertTrue(origin.doubtful());
        assertEquals(List.of("Xetra", "New York", "Stuttgart"), origin.rows().stream().map(KnownPrice::source).toList(), "old prices come last, the one on screen, too");
        KnownPrice abroad = origin.rows().get(1);
        assertEquals("+1,60 %", QuoteText.signedPercent(abroad.away().orElseThrow()), "63,50 USD are 50,80 €");
        assertTrue(abroad.details().getLast().startsWith("Umgerechnet 50,80 €"), abroad.details().toString());
    }

    @Test void aClosedVenueAndADelayedOneSayWhy() {
        Instant evening = NOW.minusSeconds(17 * 3600);
        PriceOrigin closed = origin(ProductLink.itself(SHARE), XETRA, NIGHT, share(XETRA, "50.00", 9000, NIGHT.minusSeconds(4 * 3600 + 45 * 60)), share(STUTTGART, "50.02", 10, evening));
        assertEquals("Von 17:35:00. Dort ist geschlossen, weiter geht es morgen um 09:00.", closed.age());
        assertEquals("Gerade hat kein anderer Platz einen aktuellen Kurs.", closed.agreement());
        KnownPrice silent = closed.rows().stream().filter(row -> row.source().equals("Xetra")).findFirst().orElseThrow();
        assertEquals("öffnet morgen um 09:00", silent.remark(), "short enough for a table");
        assertTrue(silent.details().contains("Geschlossen, öffnet morgen um 09:00"), silent.details().toString());
        MarketDataSnapshot late = new MarketDataSnapshot(STUTTGART, "delayed", quote("50.00", NOW.minusSeconds(900)), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), NOW);
        assertEquals("Vor 15 Minuten. Dieser Platz liefert seine Kurse verzögert.", origin(ProductLink.itself(SHARE), STUTTGART, NOW, late).age());
    }

    @Test void whereNobodyHasAPriceOthersMay() {
        PriceOrigin origin = origin(ProductLink.itself(SHARE), STUTTGART, NOW, share(XETRA, "50.70", 9000, NOW));
        assertTrue(origin.shown().price().isEmpty());
        assertEquals("", origin.from() + origin.age());
        assertEquals("Einen aktuellen Kurs gibt es bei Xetra.", origin.agreement());
    }

    @Test void aWarrantIsWorthWhatTheIssuerPaysAndFollowsAShare() {
        ProductLink link = ProductLink.itself(WARRANT).to(SHARE, Optional.of(XETRA));
        List<VenueQuote> venues = List.of(venue(offer(ISSUER, "2.12", "2.14")), venue(offer(BOARD, "2.09", "2.17")));
        PriceOrigin origin = PriceOrigin.of(new PriceOrigin.Known(link, ISSUER, venues, reckoned("50.06"), share(XETRA, "50.00", 9000, NOW), null, CurrencyRates.none(), "comdirect"), NOW, BERLIN);
        assertEquals("Vom Emittenten, geliefert von comdirect. So viel zahlt er dir für ein Stück.", origin.from());
        assertEquals("Ja, Stuttgart liegt 1,42 % daneben.", origin.agreement(), "bid and ask lie further apart there");
        PriceOrigin.Behind behind = origin.behind().orElseThrow();
        assertEquals(SHARE, behind.share());
        assertEquals("50,00 € bei Xetra, gerade eben. Der Emittent rechnet mit 50,06 €.", behind.words());
        assertEquals(List.of("Musterbank (Indikation): 50,06 €, von 11:00:00", "Unverbindlich."), behind.more(), "when it was made can be read, too");
        assertEquals(List.of("Musterbank", "Stuttgart"), origin.rows().stream().map(KnownPrice::source).toList(), "the issuer makes the price");
        assertEquals("", origin.rows().getLast().remark(), "where a warrant is traded most means nothing");
        assertEquals(2, origin.rows().size(), "what is said about the share is no price of the warrant");
        PriceOrigin late = PriceOrigin.of(new PriceOrigin.Known(link, ISSUER, venues, null, share(XETRA, "50.00", 9000, NIGHT.minusSeconds(17100)), null, CurrencyRates.none(), ""), NIGHT, BERLIN);
        assertEquals("50,00 € bei Xetra, von 17:35:00. Dort ist geschlossen, solange schätzt der Emittent ihn selbst.", late.behind().orElseThrow().words());
        assertTrue(late.from().startsWith("Vom Emittenten, für die Demo erfunden."), late.from());
        assertEquals("Von 11:00:00. Seitdem hat er keinen neuen gestellt.", late.age());
    }

    @Test void aCentIsNothingForACheapWarrantButFourAre() {
        ProductLink link = ProductLink.itself(WARRANT).to(SHARE, Optional.of(XETRA));
        assertEquals("Ja, Stuttgart liegt 8,33 % daneben.", agreement(link, offer(ISSUER, "0.12", "0.13"), offer(BOARD, "0.11", "0.12")));
        assertEquals("Nicht ganz sicher: Stuttgart nennt 2,08 €, 1,89 % weniger.", agreement(link, offer(ISSUER, "2.12", "2.14"), offer(BOARD, "2.08", "2.10")));
        assertTrue(PriceOrigin.of(new PriceOrigin.Known(ProductLink.itself(WARRANT), ISSUER, List.of(venue(offer(ISSUER, "2.12", "2.14"))), null, null, null, CurrencyRates.none(), ""), NOW,
                BERLIN).behind().isEmpty(), "nobody knows yet what it follows");
    }

    private static String agreement(ProductLink link, MarketDataSnapshot... snapshots) {
        List<VenueQuote> venues = List.of(snapshots).stream().map(PriceOriginTest::venue).toList();
        return PriceOrigin.of(new PriceOrigin.Known(link, venues.getFirst().listing(), venues, null, null, null, CurrencyRates.none(), ""), NOW, BERLIN).agreement();
    }

    @Test void theMajorityOfTheOthersCounts() {
        assertEquals("Ja, 2 von 3 anderen aktuellen Kursen liegen höchstens 0,20 % daneben.", origin(ProductLink.itself(SHARE), XETRA, NOW, share(XETRA, "50.00", 9000, NOW),
                share(STUTTGART, "50.10", 300, NOW), share(venue(SHARE, "GTX", "Gettex", "EUR"), "49.95", 200, NOW), share(venue(SHARE, "TDG", "Tradegate", "EUR"), "52", 100, NOW)).agreement());
        PriceOrigin alone = origin(ProductLink.itself(SHARE), XETRA, NOW, share(XETRA, "50.00", 9000, NOW), share(STUTTGART, "51", 300, NOW), share(venue(SHARE, "GTX", "Gettex", "EUR"), "51.10", 200, NOW));
        assertEquals("Eher nicht: Die anderen aktuellen Kurse liegen bei 51,05 €, 2,10 % mehr.", alone.agreement());
        assertEquals(List.of("meister Handel heute", "weicht ab", "weicht ab"), alone.rows().stream().map(KnownPrice::remark).toList());
    }

    @Test void othersThanTheVenuesAreNamedButNotAskedForTheirOpinion() {
        PriceOrigin origin = PriceOrigin.of(new PriceOrigin.Known(ProductLink.itself(SHARE), XETRA, List.of(venue(share(XETRA, "50.00", 9000, NOW))), reckoned("52"), null, null, CurrencyRates.none(),
                "comdirect"), NOW, BERLIN);
        assertEquals("", origin.agreement());
        assertEquals("nicht handelbar, vom Emittenten", origin.rows().getLast().remark());
        assertEquals(new BigDecimal("52.00"), origin.rows().getLast().price().orElseThrow());
    }

    @Test void anIndexIsCalculated() {
        Listing only = venue(INDEX, "IX", "Index", "EUR");
        PriceOrigin origin = origin(ProductLink.itself(INDEX), only, NOW, share(only, "24512.30", 1, NOW));
        assertEquals("Vom Anbieter des Index, geliefert von comdirect. Er berechnet ihn laufend aus den Kursen der Aktien darin.", origin.from());
        assertEquals("Nur hier gibt es einen Kurs dafür.", origin.why().words());
        assertEquals("", origin.agreement());
    }

    // ---- invented quotes ----

    private static PriceOrigin origin(ProductLink link, Listing listing, Instant now, MarketDataSnapshot... snapshots) {
        List<VenueQuote> venues = List.of(snapshots).stream().map(snapshot -> VenueQuote.of(snapshot.listing(), snapshot, now)).toList();
        return PriceOrigin.of(new PriceOrigin.Known(link, listing, venues, null, null, null, dollars(), "comdirect"), now, BERLIN);
    }

    private static VenueQuote venue(MarketDataSnapshot snapshot) {
        return VenueQuote.of(snapshot.listing(), snapshot, NOW);
    }

    private static MarketDataSnapshot share(Listing venue, String last, int pieces, Instant at) {
        return new MarketDataSnapshot(venue, "realtime", quote(last, at), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(new BigDecimal(pieces)), at);
    }

    private static MarketDataSnapshot foreign(Listing venue, String last, Instant at) {
        return share(venue, last, 100, at);
    }

    private static MarketDataSnapshot offer(Listing venue, String bid, String ask) {
        return new MarketDataSnapshot(venue, "realtime", Optional.empty(), quote(bid, NOW), quote(ask, NOW), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), NOW);
    }

    private static Optional<Quote> quote(String price, Instant at) {
        return Optional.of(new Quote(new BigDecimal(price), BigDecimal.TEN, at));
    }

    /** The issuer names a price of the share. */
    private static ConsolidatedPrice reckoned(String price) {
        PriceCandidate candidate = new PriceCandidate("issuer", "Musterbank (Indikation)", PriceKind.ISSUER_INDICATION, new BigDecimal(price), null, null, "EUR", NOW, DataQuality.LIVE, null,
                false, InstrumentRef.of(WARRANT), "", true, "Unverbindlich.");
        SourceRating rating = new SourceRating(candidate, Optional.of(new BigDecimal(price)), null, DataQuality.LIVE, Optional.empty(), null, Optional.empty(), PriceGrade.LIVE_INDICATIVE, 1,
                Map.of(), List.of());
        return new ConsolidatedPrice(new UnderlyingId("DEMO"), "Demo AG", "EUR", NOW, null, List.of(rating), Map.of(), List.of());
    }

    private static CurrencyRates dollars() {
        ExchangeRate rate = new ExchangeRate("USD", "EUR", new BigDecimal("0.8"), ExchangeRate.Kind.QUOTED, LocalDate.of(2026, 1, 14), NOW, "Beispiel", DataQuality.FIXTURE);
        return new CurrencyRates() {
            @Override public Optional<ExchangeRate> rate(String from, String to) { return from.equals("USD") && to.equals("EUR") ? Optional.of(rate) : Optional.empty(); }
            @Override public Optional<ExchangeRate> rateOn(String from, String to, LocalDate day) { return rate(from, to); }
            @Override public String missing(String from, String to) { return "fehlt"; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
    }

    private static Listing venue(Instrument of, String exchange, String name, String currency) {
        return new Listing(new ListingId(of.id() + "." + exchange), of.id(), exchange, name, currency, BigDecimal.ONE);
    }

    private static Instrument instrument(String id, String name, String type, String issuer) {
        return new Instrument(id, name, "", "EUR", "", "", BigDecimal.ONE, List.of(), "", type, issuer);
    }
}
