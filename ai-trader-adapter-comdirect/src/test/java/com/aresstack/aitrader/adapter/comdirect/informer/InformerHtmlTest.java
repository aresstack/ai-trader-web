package com.aresstack.aitrader.adapter.comdirect.informer;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class InformerHtmlTest {
    @Test void readsWholeNumbersWithAndWithoutGrouping() {
        assertEquals(new BigDecimal("1234.56"), InformerHtml.figure("1234,56 EUR").orElseThrow().value());
        assertEquals("EUR", InformerHtml.figure("1234,56 EUR").orElseThrow().unit());
        assertEquals(new BigDecimal("110650"), InformerHtml.figure("110650").orElseThrow().value());
        assertEquals(new BigDecimal("110650"), InformerHtml.figure("110.650").orElseThrow().value());
        assertEquals(new BigDecimal("211.53"), InformerHtml.figure("211,53 Mrd. EUR").orElseThrow().value());
        assertEquals("Mrd. EUR", InformerHtml.figure("211,53 Mrd. EUR").orElseThrow().unit());
        assertEquals(0, new BigDecimal("2.23").compareTo(InformerHtml.figure("+2,23 %").orElseThrow().value()));
    }
}
