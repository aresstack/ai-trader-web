package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts.Preview;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class OrderCostTextTest {
    private final OrderDraft draft = new OrderDraft(
            new Listing(new ListingId("SYN.TST"), "SYN", "TST", "Test", "EUR", BigDecimal.ONE),
            OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.TEN, new BigDecimal("10.2"), null, null);

    @Test void separatesTradeValueFeesAndTotal() {
        CostEstimate estimate = new CostEstimate(draft, Optional.of(new BigDecimal("102")), "EUR", "EUR",
                Optional.of(new CostEstimate.PriceBasis(new BigDecimal("10.2"), "EUR", "Limit")), List.of(
                new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Provision", new BigDecimal("4.9"), "EUR"),
                new CostEstimate.Item(CostEstimate.Phase.HOLDING, "Produktkosten p. a.", new BigDecimal("0.3"), "EUR")),
                Instant.EPOCH);
        String text = OrderCostText.describe(new Preview.Available(estimate));
        assertTrue(text.contains("Preisgrundlage: Limit 10,2 EUR"), text);
        assertTrue(text.contains("Kurswert: 102,00 EUR"), text);
        assertTrue(text.contains("Gebühren: 4,90 EUR"), text);
        assertTrue(text.contains("  · Provision: 4,90 EUR"), text);
        assertTrue(text.contains("Gesamtbetrag: 106,90 EUR"), text);
        assertTrue(text.contains("Laufende Kosten:"), text);
        assertTrue(text.contains("keine Order"), text);
    }

    @Test void costsInSeveralCurrenciesAreAddedUpInTheSettlementCurrency() {
        // One euro is 1.25 dollars: 1,000 dollars are 800 euros, 5 dollars are 4.
        CostEstimate estimate = new CostEstimate(draft, Optional.of(new BigDecimal("1000")), "USD", "EUR", Optional.empty(), List.of(
                new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Provision", new BigDecimal("12.9"), "EUR"),
                new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Börsengebühr", new BigDecimal("5"), "USD")), Instant.EPOCH);
        LocalDate day = LocalDate.of(2026, 12, 17);
        CurrencyRates rates = new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB", List.of(day),
                Map.of("USD", new double[]{1.25}))), Clock.fixed(day.atTime(17, 0).toInstant(ZoneOffset.UTC), ZoneOffset.UTC), Runnable::run);
        String text = OrderCostText.describe(new Preview.Available(estimate), rates);
        assertTrue(text.contains("Kurswert: 1.000,00 USD"), text);
        assertTrue(text.contains("Gebühren: 16,90 EUR (umgerechnet)\n"), text);
        assertTrue(text.contains("  · Börsengebühr: 5,00 USD"), text);
        assertTrue(text.contains("Gesamtbetrag: 816,90 EUR (umgerechnet)\nUmgerechnet mit 1 EUR = 1,2500 USD (Referenzkurs der EZB vom 17.12.2026)."), text);

        String without = OrderCostText.describe(new Preview.Available(estimate));
        assertTrue(without.contains("Gebühren: mehrere Währungen, keine Summe"), without);
        assertTrue(without.contains("Gesamtbetrag: nicht ermittelbar"), without);
    }

    @Test void missingCostInformationIsNeverShownAsZero() {
        CostEstimate empty = new CostEstimate(draft, Optional.empty(), "EUR", "", Optional.empty(), List.of(),
                Instant.EPOCH);
        String text = OrderCostText.describe(new Preview.Available(empty));
        assertTrue(text.contains("Kurswert: " + OrderCostText.MISSING), text);
        assertTrue(text.contains("Gebühren: " + OrderCostText.MISSING), text);
        assertTrue(text.contains("Gesamtbetrag: nicht ermittelbar"), text);
        assertFalse(text.contains("0,00"), text);
    }

    @Test void describesEveryNonAnswerState() {
        assertEquals("", OrderCostText.describe(new Preview.NotRequested()));
        assertTrue(OrderCostText.describe(new Preview.Pending(draft)).contains("abgefragt"));
        assertTrue(OrderCostText.describe(new Preview.Unavailable(draft, "nicht bestätigt"))
                .startsWith("Keine Kostenauskunft: nicht bestätigt"));
        assertTrue(OrderCostText.describe(new Preview.Failed(draft, "Zeitüberschreitung"))
                .contains("Kostenabruf fehlgeschlagen: Zeitüberschreitung"));
        assertTrue(OrderCostText.describe(new Preview.Stale(new Preview.Pending(draft))).contains("neu berechnen"));
    }
}
