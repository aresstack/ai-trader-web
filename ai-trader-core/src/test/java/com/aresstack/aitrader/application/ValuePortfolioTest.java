package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.PortfolioPosition;
import com.aresstack.aitrader.domain.PortfolioValuation;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

class ValuePortfolioTest {
    @Test void appliesFactorAndConversionWithoutInventingMissingValues() {
        PortfolioPosition complete = new PortfolioPosition("SYNTH", new BigDecimal("2"),
                new BigDecimal("10"), new BigDecimal("12"), new BigDecimal("100"),
                "USD", new BigDecimal("0.9"));
        PortfolioPosition noPrice = new PortfolioPosition("OTHER", BigDecimal.ONE,
                BigDecimal.ONE, null, BigDecimal.ONE, "EUR", null);
        PortfolioValuation result = new ValuePortfolio().calculate(Arrays.asList(complete, noPrice), "EUR");
        assertEquals(0, new BigDecimal("2160").compareTo(result.knownValue()));
        assertEquals(0, new BigDecimal("360").compareTo(result.knownUnrealisedProfit()));
        assertEquals(1, result.missingValueCount());
        assertTrue(result.totalValue().isEmpty());
        assertTrue(result.unrealisedProfit().isEmpty());
    }

    @Test void missingExchangeRatePreventsCompleteTotal() {
        PortfolioPosition position = new PortfolioPosition("SYNTH", BigDecimal.ONE,
                BigDecimal.ONE, BigDecimal.TEN, BigDecimal.ONE, "USD", null);
        PortfolioValuation result = new ValuePortfolio().calculate(Arrays.asList(position), "EUR");
        assertTrue(result.totalValue().isEmpty());
        assertEquals(1, result.missingValueCount());
    }

    @Test void distinguishesMissingCostFromMissingValuation() {
        PortfolioPosition position = new PortfolioPosition("SYNTH", BigDecimal.TEN,
                null, new BigDecimal("5"), BigDecimal.ONE, "EUR", null);
        PortfolioValuation result = new ValuePortfolio().calculate(Arrays.asList(position), "EUR");
        assertEquals(0, new BigDecimal("50").compareTo(result.totalValue().get()));
        assertTrue(result.unrealisedProfit().isEmpty());
        assertEquals(1, result.missingProfitCount());
    }
}
