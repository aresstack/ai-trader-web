package com.aresstack.aitrader.adapter.demo;

import com.aresstack.aitrader.application.OrderFormRules;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft.Type;
import com.aresstack.aitrader.domain.OrderDraft.Validity;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class DemoOrderCapabilitiesTest {
    private final DemoOrderCapabilities port = new DemoOrderCapabilities();
    private final OrderFormRules rules = new OrderFormRules();

    @Test void venuesDifferAndUnknownVenuesStayUnknown() {
        var exchange = rules.options(port.capabilities(listing("xetra")));
        assertEquals(List.of(Type.values()), exchange.types());
        assertTrue(exchange.followUp());
        assertEquals(OrderCapabilities.Source.SYNTHETIC, exchange.source());

        var otc = rules.options(port.capabilities(listing("OTC")));
        assertEquals(List.of(Type.MARKET, Type.LIMIT), otc.types());
        assertFalse(otc.followUp());

        var regional = rules.options(port.capabilities(listing("REGIONAL")));
        assertTrue(regional.offers(Type.TRAILING_STOP));
        assertFalse(regional.offers(Type.OCO));
        assertEquals(List.of(Validity.GOOD_FOR_DAY, Validity.END_OF_MONTH), regional.validities());

        var other = port.capabilities(listing("ELSEWHERE"));
        assertFalse(other.known());
        assertFalse(rules.options(other).confirmed());
    }

    private static Listing listing(String exchange) {
        return new Listing(new ListingId("SYN." + exchange), "SYN", exchange, exchange, "EUR", BigDecimal.ONE);
    }
}
