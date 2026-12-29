package demo.ui.fx.account;

import com.aresstack.aitrader.application.ValueAccountPositions;
import com.aresstack.aitrader.domain.AccountPortfolio;
import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.PositionValuation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Invented figures only. */
class ValuationNoteTest {
    private static final Instant NOW = Instant.parse("2026-12-18T14:00:05Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");

    @Test void amountsHaveTwoDecimalsAndGermanSeparators() {
        assertEquals("600,00", AmountText.amount(new BigDecimal("599.9999999999999")));
        assertEquals("1.234,50 EUR", AmountText.amount(new BigDecimal("1234.5"), "EUR"));
        assertEquals("0,00 USD", AmountText.amount(BigDecimal.ZERO, "USD"));
        assertEquals("2,35", AmountText.amount(new BigDecimal("2.345")), "half up, as a bank rounds");
        assertEquals("–", AmountText.amount(null));
    }

    @Test void namesThePriceBehindTheBrokerValueAndTheTotalsAtOtherPrices() {
        AccountPosition position = new AccountPosition("SYN-W", new BigDecimal("250"), new BigDecimal("2"),
                new BigDecimal("599.9999999999999"));
        PositionValuation valued = value(position, "2.41", "2.40", "2.42");
        String text = ValuationNote.text(new AccountPortfolio(position.netValue(), "EUR", List.of(position)),
                List.of(valued), NOW, BERLIN);
        assertTrue(text.startsWith("Positionswert laut Broker: 600,00 EUR, ohne Guthaben"), text);
        assertTrue(text.contains("Stand 15:00:05"), text);
        assertTrue(text.contains("Synthetic W: 250 × 2,40 = Geld Synthetic Exchange (Geld 2,40 · Brief 2,42 · Letzter 2,41)"), text);
        assertTrue(text.contains("zum Geldkurs 600,00 EUR · zur Mitte 602,50 EUR · zum Briefkurs 605,00 EUR"), text);
        assertEquals("2,40 · Geld", AmountText.basis(valued));
    }

    @Test void saysSoWhenNoPriceOfTheListingFits() {
        AccountPosition position = new AccountPosition("SYN-W", new BigDecimal("250"), new BigDecimal("2"),
                new BigDecimal("590"));
        PositionValuation valued = value(position, "2.41", "2.40", "2.42");
        String text = ValuationNote.text(new AccountPortfolio(position.netValue(), "EUR", List.of(position)),
                List.of(valued), NOW, BERLIN);
        assertTrue(text.contains("250 × 2,36, passt zu keinem Kurs von Synthetic Exchange"), text);
        assertEquals("2,36", AmountText.basis(valued));
    }

    @Test void anEmptyDepotOnlyNamesTheBrokerValue() {
        String text = ValuationNote.text(new AccountPortfolio(BigDecimal.ZERO, "EUR", List.of()), List.of(), NOW, BERLIN);
        assertTrue(text.startsWith("Positionswert laut Broker: 0,00 EUR"), text);
        assertFalse(text.contains("Kurs dahinter"), text);
    }

    private static PositionValuation value(AccountPosition position, String last, String bid, String ask) {
        Listing listing = new Listing(new ListingId("SYN-W.SYNX"), "SYN-W", "SYNX", "Synthetic Exchange", "EUR", null);
        Instrument instrument = new Instrument("SYN-W", "Synthetic W", "", "", "XS0000000000", "SYN000",
                BigDecimal.ONE, List.of("SYNX"));
        MarketDataSnapshot quote = new MarketDataSnapshot(listing, "realtime",
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(last), null, NOW)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(bid), null, NOW)),
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(ask), null, NOW)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW);
        return new ValueAccountPositions().value(position, "EUR", instrument, listing, quote, NOW);
    }
}
