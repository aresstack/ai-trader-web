package demo.ui.fx.practice;

import com.aresstack.aitrader.application.chart.PriceLines;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.application.practice.PracticePosition;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PracticeLinesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T17:00:00Z");
    private static final Instrument SHARE = new Instrument("demo-a", "Demo US Corp", "Demo", "USD", "DEMO00000001", "DEMO01", BigDecimal.ONE, List.of("XNAS", "TGAT"));

    private static Listing listing(String exchange, String currency) {
        return new Listing(new ListingId("demo-a." + exchange), "demo-a", exchange, exchange, currency, BigDecimal.ONE);
    }

    /** A US share that was bought in euros at a German venue also has its line on the chart of the US exchange. */
    @Test void whatWasPaidInEurosHasALineOnADollarChart() {
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(LocalDate.of(2026, 3, 2)),
                Map.of("USD", new double[]{1.25}))), Clock.fixed(NOW, ZoneId.of("Europe/Berlin")), Runnable::run);
        Listing german = listing("TGAT", "EUR"), american = listing("XNAS", "USD");
        PracticePosition position = new PracticePosition(new AccountId("practice-1"), "Übungskonto", false, SHARE, german, new BigDecimal("8"), new BigDecimal("121.50"),
                new BigDecimal("120.39"), null, null, new BigDecimal("960"), BigDecimal.ZERO, BigDecimal.ZERO, null, null, "", NOW);

        PriceLines.Line there = PracticeLines.bought(position, american, rates).orElseThrow();
        assertEquals(new BigDecimal("150.49"), there.price());
        assertEquals("Übung: 8 Stück zu 120,39 EUR", there.label());
        PriceLines.Line here = PracticeLines.bought(position, german, rates).orElseThrow();
        assertEquals(new BigDecimal("120.39"), here.price());
        assertEquals("Übung: 8 Stück", here.label());
        assertTrue(PracticeLines.bought(position, american, CurrencyRates.none()).isEmpty(), "never at a wrong price");
    }
}
