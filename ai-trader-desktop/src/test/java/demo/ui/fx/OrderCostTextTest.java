package demo.ui.fx;

import com.aresstack.aitrader.application.EstimateOrderCosts.Preview;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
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
