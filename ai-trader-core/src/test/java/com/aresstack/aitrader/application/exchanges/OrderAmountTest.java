package com.aresstack.aitrader.application.exchanges;

import com.aresstack.aitrader.domain.trading.Money;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** How much an order is about, and how prices, spreads and times are written. */
class OrderAmountTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instant NOON = Instant.parse("2026-01-14T11:00:00Z");

    private static BigDecimal number(String text) {
        return new BigDecimal(text);
    }

    @Test void aSumOfMoneyBuysWholePieces() {
        OrderAmount sum = OrderAmount.money(number("2000"));
        assertEquals(number("19"), sum.at(number("100.30"), null));
        assertEquals(number("1639"), sum.at(number("1.22"), null));
        assertEquals(BigDecimal.ONE, sum.at(number("2400"), null), "a dear share is compared by the piece");
        assertEquals(number("250"), OrderAmount.pieces(number("250")).at(number("1.22"), null));
    }

    @Test void theNumberStaysWhileThePriceOnlyTrembles() {
        OrderAmount sum = OrderAmount.money(number("2000"));
        BigDecimal pieces = sum.at(number("1.22"), null);
        for (String price : new String[] {"1.21", "1.23", "1.25"}) assertEquals(pieces, sum.at(number(price), pieces), price);
        assertEquals(number("1538"), sum.at(number("1.30"), pieces), "a price that has moved gives a new number");
        assertEquals(number("1818"), sum.at(number("1.10"), pieces));
        assertEquals(pieces, sum.at(null, pieces), "without a price the last number stays");
        assertEquals(BigDecimal.ONE, sum.at(null, null));
    }

    @Test void nothingIsNoOrder() {
        assertThrows(IllegalArgumentException.class, () -> OrderAmount.money(BigDecimal.ZERO));
        assertThrows(IllegalArgumentException.class, () -> OrderAmount.pieces(null));
    }

    @Test void pricesAndGapsAreWrittenAsPeopleSayThem() {
        assertEquals("2.004,90 €", QuoteText.money(new Money(number("2004.9"), "EUR")));
        assertEquals("1.250,00 USD", QuoteText.money(new Money(number("1250"), "USD")));
        assertEquals("1,225", QuoteText.price(number("1.225")));
        assertEquals("99,80", QuoteText.price(number("99.8"), "EUR"));
        assertEquals("99,80 USD", QuoteText.price(number("99.8"), "USD"));
        assertEquals("1 Cent", QuoteText.gap(number("0.01"), "EUR"));
        assertEquals("0,5 Cent", QuoteText.gap(number("0.005"), "EUR"));
        assertEquals("1,20 €", QuoteText.gap(number("1.2"), "EUR"));
        assertEquals("0,05 USD", QuoteText.gap(number("0.05"), "USD"));
        assertEquals("+1,20 %", QuoteText.signedPercent(number("1.2")));
        assertEquals("−0,35 %", QuoteText.signedPercent(number("-0.35")));
        assertEquals("0,00 %", QuoteText.signedPercent(number("-0.001")));
        assertEquals("12.400", QuoteText.volume(number("12400")));
        assertEquals("3,2 Mio.", QuoteText.volume(number("3210000")));
    }

    @Test void agesAndHoursSayWhatMatters() {
        assertEquals("jetzt", QuoteText.age(NOON.minusSeconds(3), NOON, BERLIN));
        assertEquals("vor 20 s", QuoteText.age(NOON.minusSeconds(25), NOON, BERLIN));
        assertEquals("vor 4 min", QuoteText.age(NOON.minusSeconds(290), NOON, BERLIN));
        assertEquals("09:30", QuoteText.age(NOON.minusSeconds(9000), NOON, BERLIN));
        assertEquals("13.01. 22:00", QuoteText.age(Instant.parse("2026-01-13T21:00:00Z"), NOON, BERLIN));

        assertEquals("bis 22:00", QuoteText.session(new VenueSession(VenueSession.State.OPEN, Optional.of(Instant.parse("2026-01-14T21:00:00Z"))), NOON, BERLIN));
        assertEquals("ab 15:30", QuoteText.session(new VenueSession(VenueSession.State.CLOSED, Optional.of(Instant.parse("2026-01-14T14:30:00Z"))), NOON, BERLIN));
        assertEquals("ab Mo. 09:00", QuoteText.session(new VenueSession(VenueSession.State.CLOSED, Optional.of(Instant.parse("2026-01-19T08:00:00Z"))), NOON, BERLIN));
        assertEquals("geschlossen", QuoteText.session(new VenueSession(VenueSession.State.CLOSED, Optional.empty()), NOON, BERLIN));
        assertEquals("", QuoteText.session(VenueSession.UNKNOWN, NOON, BERLIN));
    }
}
