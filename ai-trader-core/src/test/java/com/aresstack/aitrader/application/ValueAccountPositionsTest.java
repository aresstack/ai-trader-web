package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.AccountPosition;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.PortfolioSummary;
import com.aresstack.aitrader.domain.PositionValuation;
import com.aresstack.aitrader.domain.PositionValuation.PriceStatus;
import com.aresstack.aitrader.domain.PositionValuation.ValueSource;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Synthetic positions only; no account data. */
class ValueAccountPositionsTest {
    private static final Instant NOW = Instant.parse("2026-12-18T14:00:00Z");
    private final ValueAccountPositions valuation = new ValueAccountPositions(Duration.ofMinutes(30));

    @Test void usesBrokerValueAndDerivesCostAndUnrealisedProfit() {
        AccountPosition position = position("SYN-1", "10", "50", "600");
        PositionValuation result = valuation.value(position, "EUR", instrument("SYN-1", "1"),
                listing("SYN-1", "EUR", null), quote("SYN-1", "EUR", "61", NOW.minusSeconds(60)), NOW);
        assertEquals(ValueSource.BROKER, result.valueSource());
        assertEquals(0, new BigDecimal("600").compareTo(result.marketValue()));
        assertEquals(0, new BigDecimal("500").compareTo(result.costBasis()));
        assertEquals(0, new BigDecimal("100").compareTo(result.unrealisedProfit()));
        assertEquals(new BigDecimal("20.00"), result.unrealisedProfitPercent());
        assertEquals(PriceStatus.CURRENT, result.priceStatus());
        assertEquals(0, new BigDecimal("61").compareTo(result.lastPrice()));
        assertEquals("Synthetic SYN-1", result.displayName());
    }

    @Test void appliesPriceFactorOfListingBeforeInstrument() {
        AccountPosition bond = position("SYN-B", "1000", "98", "990");
        PositionValuation result = valuation.value(bond, "EUR", instrument("SYN-B", "1"),
                listing("SYN-B", "EUR", "0.01"), null, NOW);
        assertEquals(0, new BigDecimal("980").compareTo(result.costBasis()));
        assertEquals(0, BigDecimal.TEN.compareTo(result.unrealisedProfit()));
        assertEquals(PriceStatus.MISSING, result.priceStatus());
    }

    @Test void leavesCostOpenWhileInstrumentIsUnknown() {
        PositionValuation result = valuation.value(position("SYN-X", "3", "10", "33"), "EUR",
                null, null, null, NOW);
        assertNull(result.costBasis());
        assertNull(result.unrealisedProfit());
        assertEquals(ValueSource.BROKER, result.valueSource());
        assertEquals("SYN-X", result.displayName());
    }

    @Test void calculatesMissingValueOnlyInPortfolioCurrencyAndMarksIt() {
        AccountPosition noValue = position("SYN-2", "4", "20", null);
        PositionValuation euro = valuation.value(noValue, "EUR", instrument("SYN-2", "1"), null,
                quote("SYN-2", "EUR", "25", NOW), NOW);
        assertEquals(ValueSource.CALCULATED, euro.valueSource());
        assertEquals(0, new BigDecimal("100").compareTo(euro.marketValue()));
        assertEquals(0, new BigDecimal("20").compareTo(euro.unrealisedProfit()));

        PositionValuation dollar = valuation.value(noValue, "EUR", instrument("SYN-2", "1"), null,
                quote("SYN-2", "USD", "25", NOW), NOW);
        assertEquals(ValueSource.NONE, dollar.valueSource());
        assertNull(dollar.marketValue());
        assertNull(dollar.unrealisedProfit());
        assertEquals("USD", dollar.priceCurrency());
        assertEquals(0, new BigDecimal("80").compareTo(dollar.costBasis()));
    }

    @Test void marksOldOrUntimedQuotesAsStale() {
        AccountPosition position = position("SYN-3", "1", "1", "1");
        assertEquals(PriceStatus.STALE, valuation.value(position, "EUR", instrument("SYN-3", "1"), null,
                quote("SYN-3", "EUR", "1", NOW.minus(Duration.ofHours(2))), NOW).priceStatus());
        assertEquals(PriceStatus.STALE, valuation.value(position, "EUR", instrument("SYN-3", "1"), null,
                quote("SYN-3", "EUR", "1", null), NOW).priceStatus());
    }

    @Test void summaryIsCompleteOnlyWhenEveryOpenPositionContributes() {
        PositionValuation a = valuation.value(position("SYN-1", "10", "50", "600"), "EUR",
                instrument("SYN-1", "1"), null, quote("SYN-1", "EUR", "60", NOW), NOW);
        PositionValuation b = valuation.value(position("SYN-2", "5", "10", "40"), "EUR",
                instrument("SYN-2", "1"), null, quote("SYN-2", "EUR", "8", NOW.minus(Duration.ofDays(1))), NOW);
        PositionValuation closed = valuation.value(position("SYN-0", "0", null, "0"), "EUR", null, null, null, NOW);
        PortfolioSummary complete = valuation.summarize(List.of(a, b, closed), "EUR");
        assertEquals(2, complete.positionCount());
        assertEquals(0, new BigDecimal("550").compareTo(complete.costBasis().orElseThrow()));
        assertEquals(0, new BigDecimal("90").compareTo(complete.unrealisedProfit().orElseThrow()));
        assertEquals(new BigDecimal("16.36"), complete.unrealisedProfitPercent().orElseThrow());
        assertEquals(1, complete.stalePrices());

        PositionValuation unknown = valuation.value(position("SYN-X", "1", "5", "6"), "EUR", null, null, null, NOW);
        PortfolioSummary partial = valuation.summarize(List.of(a, unknown), "EUR");
        assertTrue(partial.costBasis().isEmpty());
        assertTrue(partial.unrealisedProfit().isEmpty());
        assertEquals(1, partial.missingProfit());
        assertEquals(0, new BigDecimal("100").compareTo(partial.knownUnrealisedProfit()));
        assertEquals(1, partial.missingPrices());

        PortfolioSummary otherCurrency = valuation.summarize(List.of(a), "USD");
        assertTrue(otherCurrency.unrealisedProfit().isEmpty());
    }

    @Test void emptyDepotHasNoTotals() {
        PortfolioSummary empty = valuation.summarize(List.of(), "EUR");
        assertEquals(0, empty.positionCount());
        assertTrue(empty.costBasis().isEmpty());
        assertTrue(empty.unrealisedProfitPercent().isEmpty());
    }

    private static AccountPosition position(String id, String quantity, String averageCost, String netValue) {
        return new AccountPosition(id, decimal(quantity), decimal(averageCost), decimal(netValue));
    }

    private static Instrument instrument(String id, String priceFactor) {
        return new Instrument(id, "Synthetic " + id, "", "", "XS0000000000", "SYN000",
                decimal(priceFactor), List.of("SYNX"));
    }

    private static Listing listing(String id, String currency, String priceFactor) {
        return new Listing(new ListingId(id + ".SYNX"), id, "SYNX", "Synthetic Exchange", currency, decimal(priceFactor));
    }

    private static MarketDataSnapshot quote(String id, String currency, String price, Instant time) {
        return new MarketDataSnapshot(listing(id, currency, null), "realtime",
                Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.ONE, time)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), NOW);
    }

    private static BigDecimal decimal(String value) {
        return value == null ? null : new BigDecimal(value);
    }
}
