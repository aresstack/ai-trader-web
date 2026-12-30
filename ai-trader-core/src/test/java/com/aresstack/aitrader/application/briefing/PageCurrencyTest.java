package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** An American share at a German venue: the page speaks euros, whatever currency its daily prices are in. */
class PageCurrencyTest {
    private static final Instant NOW = Instant.parse("2026-03-04T19:30:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 3, 4);
    private final CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(LocalDate.of(2026, 3, 3)),
            Map.of("USD", new double[]{1.25}))), Clock.fixed(NOW, ZoneId.of("Europe/Berlin")), Runnable::run);
    private final PriceRange year = new PriceRange(new BigDecimal("150"), TODAY.minusMonths(9), new BigDecimal("250"), TODAY.minusMonths(2), TODAY.minusYears(1));

    /** The page of the chip maker, whose daily prices end at 100 dollars, as seen at a venue. */
    private static StockBriefing page(String exchange, String currency) {
        Subject subject = Subject.of(Market.share(Market.CHIP, "Demo Chip Corp"), Market.listing(Market.CHIP, exchange, currency), Market.MAP);
        return StockBriefing.of(subject, BriefingFacts.none().with(BriefingFacts.PRICES,
                Market.series(Market.CHIP, "Demo Chip Corp", "USD", Market.quiet(260, 100, 0)), NOW), null, NOW);
    }

    @Test void atAGermanVenueTheRangeAndEveryOtherPriceAreInEuros() {
        PageCurrency euros = PageCurrency.of(page("TGT", "EUR"), new BigDecimal("180"), "EUR", rates);
        assertEquals("EUR", euros.currency());
        assertTrue(euros.abroad());
        PriceRange shown = euros.shown(year, TODAY);
        assertEquals(0, new BigDecimal("120").compareTo(shown.low()), "150 dollars");
        assertEquals(0, new BigDecimal("200").compareTo(shown.high()), "250 dollars");
        assertEquals(year.highOn(), shown.highOn());
        assertEquals(10, shown.belowHigh(euros.price()), 0.001, "measured with the price in the head, not with the one in New York");
        assertEquals("160,00 €", euros.shown(new BigDecimal("200"), "USD").text());
        assertEquals("30,00 €", euros.shown(new BigDecimal("30"), "EUR").text());
        assertFalse(euros.shown(new BigDecimal("30"), "EUR").converted());
    }

    @Test void aPriceAboveTheOldHighIsTheNewOne() {
        PriceRange shown = PageCurrency.of(page("TGT", "EUR"), new BigDecimal("210"), "EUR", rates).shown(year, TODAY);
        assertEquals(new BigDecimal("210"), shown.high());
        assertEquals(TODAY, shown.highOn());
    }

    @Test void atHomeNothingIsConverted() {
        PageCurrency dollars = PageCurrency.of(page("NYSE", "USD"), new BigDecimal("180"), "USD", rates);
        assertFalse(dollars.abroad());
        assertSame(year.high(), dollars.shown(year, TODAY).high());
        assertEquals("37,50 $", dollars.shown(new BigDecimal("30"), "EUR").text(), "a similar company in Germany");
    }

    @Test void beforeTheFirstPriceThePageSpeaksTheCurrencyOfTheHomeMarket() {
        PageCurrency waiting = PageCurrency.of(page("TGT", "EUR"), null, "EUR", rates);
        assertEquals("USD", waiting.currency());
        assertEquals(0, new BigDecimal("100").compareTo(waiting.price()));
    }

    @Test void withoutARateTheTwoPricesOfTheShareTellIt() {
        PageCurrency euros = PageCurrency.of(page("TGT", "EUR"), new BigDecimal("80"), "EUR", CurrencyRates.none());
        assertEquals(0, new BigDecimal("200").compareTo(euros.shown(year, TODAY).high()), "100 dollars are 80 euros");
        assertEquals("30,00 GBP", euros.shown(new BigDecimal("30"), "GBP").text(), "nothing is known about pounds, so they stay pounds");
    }

    @Test void aProductsPageSpeaksTheCurrencyOfItsUnderlying() {
        Instrument call = new Instrument("I-CALL", "Call Demo Chip", "", "EUR", "DE000DEMO001", "", BigDecimal.ONE, List.of(), "", "Optionsschein", "");
        Subject subject = Subject.of(call, Market.listing("DE000DEMO001", "STU", "EUR"), Market.MAP).withCompany(Market.share(Market.CHIP, "Demo Chip Corp"), Market.MAP);
        StockBriefing page = StockBriefing.of(subject, page("NYSE", "USD").facts(), null, NOW);
        PageCurrency dollars = PageCurrency.of(page, new BigDecimal("1.20"), "EUR", rates);
        assertEquals("USD", dollars.currency());
        assertEquals(page.price(), dollars.price());
    }
}
