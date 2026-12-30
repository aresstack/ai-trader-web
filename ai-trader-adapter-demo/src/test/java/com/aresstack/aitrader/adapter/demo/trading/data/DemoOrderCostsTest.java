package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The demo bank states an order's value in the currency of its exchange and its fee in euros. */
class DemoOrderCostsTest {
    private final DemoOrderCosts costs = new DemoOrderCosts(TradingFixtures.clock(), listing -> null,
            currency -> switch (currency) {
                case "EUR" -> BigDecimal.ONE;
                case "USD" -> new BigDecimal(TradingFixtures.USD_PER_EUR);
                default -> null;
            });

    private static OrderDraft draft(String exchange, String currency, OrderDraft.Side side, String quantity, String limit) {
        Listing listing = new Listing(new ListingId("demo-x." + exchange), "demo-x", exchange, exchange, currency, BigDecimal.ONE);
        return OrderDraft.builder(listing, side, OrderDraft.Type.LIMIT, new BigDecimal(quantity)).limit(new BigDecimal(limit)).build();
    }

    private String fee(OrderDraft draft) {
        CostEstimate.Money fee = costs.answer(draft).transactionCosts().orElseThrow();
        return fee.amount().toPlainString() + " " + fee.currency();
    }

    @Test void aShareInAmericaIsBoughtInDollarsForAFeeInEuros() {
        CostEstimate estimate = costs.answer(draft("NASDAQ", "USD", OrderDraft.Side.BUY, "10", "80.00"));
        assertEquals(0, new BigDecimal("800").compareTo(estimate.tradeValue().orElseThrow()));
        assertEquals("USD", estimate.tradeCurrency());
        assertEquals("USD", estimate.priceBasis().orElseThrow().currency());
        assertEquals("EUR", estimate.settlementCurrency());
        assertEquals("12.90 EUR", fee(estimate.draft()));
    }

    @Test void aSaleIsFreeFromAThousandEurosNotFromAThousandDollars() {
        assertEquals("3.90 EUR", fee(draft("DEMO-STU", "USD", OrderDraft.Side.SELL, "10", "124.00")));
        assertEquals("0.00 EUR", fee(draft("DEMO-STU", "USD", OrderDraft.Side.SELL, "10", "125.00")));
        assertEquals("0.00 EUR", fee(draft("DEMO-STU", "EUR", OrderDraft.Side.SELL, "10", "100.00")));
    }

    @Test void withoutARateThereIsAReasonInsteadOfANumber() {
        Optional<String> reason = costs.incompatibility(draft("DEMO-TYO", "JPY", OrderDraft.Side.BUY, "10", "9000"));
        assertTrue(reason.orElseThrow().contains("Wechselkurs"), reason.toString());
        assertEquals(Optional.empty(), costs.incompatibility(draft("XETRA", "EUR", OrderDraft.Side.BUY, "10", "80.00")));
    }
}
