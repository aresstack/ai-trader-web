package demo.ui.fx.header;

import com.aresstack.aitrader.application.context.MarketContext;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.context.RateQuote;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The figures beside the clock show a published value or a dash with the reason, never a guess. Numbers are invented. */
class MarketFactsTest {
    private static final Instant NOW = Instant.parse("2026-12-29T12:00:00Z");
    private static final Listing LISTING = new Listing(new ListingId("FX.EURUSD"), "EURUSD", "FX", "Devisen", "USD", BigDecimal.ONE);

    @Test void aRateShowsItsNewestDayWithSourceAndNotice() {
        var answers = List.of(new MarketContext.Answer<>("ny-fed", "New York Fed", List.of(
                new RateQuote("EFFR", "Effektiver Leitzins", "", LocalDate.parse("2026-12-24"), 3.60, ""),
                new RateQuote("EFFR", "Effektiver Leitzins", "", LocalDate.parse("2026-12-28"), 3.58, "Zielband der Fed 3.50 bis 3.75 %"),
                new RateQuote("SOFR", "SOFR", "", LocalDate.parse("2026-12-28"), 3.62, "")), "", NOW));

        MarketFacts.Fact fact = MarketFacts.rate("Leitzins der USA", MarketFacts.US_RATE, answers, provider -> "Hinweis " + provider);

        assertEquals("3,58 %", fact.text());
        assertTrue(fact.tip().contains("Stand 28.12.2026"), fact.tip());
        assertTrue(fact.tip().contains("Zielband der Fed 3,50 bis 3,75 %"), fact.tip());
        assertTrue(fact.tip().contains("Quelle: New York Fed"), fact.tip());
        assertTrue(fact.tip().endsWith("Hinweis ny-fed"), fact.tip());
    }

    @Test void aRateWithoutAnAnswerIsADashWithTheReason() {
        var failed = List.of(new MarketContext.Answer<RateQuote>("ecb", "EZB", List.of(), "Die EZB ist nicht erreichbar.", NOW));

        MarketFacts.Fact unreachable = MarketFacts.rate("Leitzins des Euroraums", MarketFacts.EURO_RATE, failed, provider -> "");
        MarketFacts.Fact noSource = MarketFacts.rate("Leitzins des Euroraums", MarketFacts.EURO_RATE, null, provider -> "");

        assertEquals(MarketFacts.NONE, unreachable.text());
        assertTrue(unreachable.tip().contains("EZB: Die EZB ist nicht erreichbar."), unreachable.tip());
        assertEquals(MarketFacts.NONE, noSource.text());
        assertTrue(noSource.tip().contains("Keine Quelle angebunden"), noSource.tip());
    }

    @Test void thePairIsTheMiddleOfBidAndAskOrTheLastPrice() {
        MarketFacts.Fact middle = MarketFacts.pair("Euro in US-Dollar", snapshot("1.0430", "1.0434", "1.0500"));
        MarketFacts.Fact last = MarketFacts.pair("Euro in US-Dollar", snapshot(null, "1.0434", "1.0500"));
        MarketFacts.Fact nothing = MarketFacts.pair("Euro in US-Dollar", snapshot(null, null, null));

        assertEquals("1,0432", middle.text());
        assertTrue(middle.tip().contains("Geld 1,0430 · Brief 1,0434"), middle.tip());
        assertEquals("1,0500", last.text());
        assertEquals(MarketFacts.NONE, nothing.text());
    }

    private static MarketDataSnapshot snapshot(String bid, String ask, String last) {
        return new MarketDataSnapshot(LISTING, "live", quote(last), quote(bid), quote(ask), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), NOW);
    }

    private static Optional<MarketDataSnapshot.Quote> quote(String price) {
        return price == null ? Optional.empty() : Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), null, NOW));
    }
}
