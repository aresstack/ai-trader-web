package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.currency.ReferenceRateSource;
import com.aresstack.aitrader.application.currency.ReferenceRateTable;
import com.aresstack.aitrader.application.currency.SharedCurrencyRates;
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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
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

    /** One dollar is 0.80 euros and one pound 1.25. */
    @Test void aCalculatedValueInAnotherCurrencyIsConverted() {
        ValueAccountPositions converting = new ValueAccountPositions(new SharedCurrencyRates(ReferenceRateSource.fixed(ReferenceRateTable.of("Referenzkurs der EZB",
                List.of(LocalDate.of(2026, 12, 18)), Map.of("USD", new double[] {1.25}, "GBP", new double[] {0.80}))), Clock.fixed(NOW, ZoneOffset.UTC), Runnable::run));
        AccountPosition noValue = position("SYN-2", "4", "15", null);

        PositionValuation dollar = converting.value(noValue, "EUR", instrument("SYN-2", "1"), null, quote("SYN-2", "USD", "25", NOW), NOW);
        assertEquals(ValueSource.CALCULATED, dollar.valueSource());
        assertEquals(0, new BigDecimal("80").compareTo(dollar.marketValue()), "100 dollars: " + dollar.marketValue());
        assertEquals(0, new BigDecimal("20").compareTo(dollar.unrealisedProfit()));
        assertEquals(new BigDecimal("33.33"), dollar.unrealisedProfitPercent());
        assertEquals("EUR", dollar.currency());
        assertEquals("USD", dollar.priceCurrency(), "the price itself stays as the venue quotes it");

        PositionValuation pence = converting.value(noValue, "EUR", instrument("SYN-2", "1"), null, quote("SYN-2", "GBX", "1600", NOW), NOW);
        assertEquals(0, new BigDecimal("80").compareTo(pence.marketValue()), "64 pounds: " + pence.marketValue());

        PositionValuation unknown = converting.value(noValue, "EUR", instrument("SYN-2", "1"), null, quote("SYN-2", "CHF", "25", NOW), NOW);
        assertEquals(ValueSource.NONE, unknown.valueSource(), "without a rate nothing is guessed");

        PositionValuation broker = converting.value(position("SYN-2", "4", "15", "79.50"), "EUR", instrument("SYN-2", "1"), null, quote("SYN-2", "USD", "25", NOW), NOW);
        assertEquals(ValueSource.BROKER, broker.valueSource(), "the bank's own figure wins");
        assertEquals(new BigDecimal("79.50"), broker.marketValue());

        PositionValuation atBid = converting.value(position("SYN-2", "4", "15", "76.80"), "EUR", instrument("SYN-2", "1"), null,
                bidAsk("SYN-2", "USD", "24.50", "24", "25"), NOW);
        assertEquals(java.util.Set.of(PositionValuation.BasisPrice.BID), atBid.basis().matches(), "96 dollars at the bid");
        assertEquals(new BigDecimal("80.00"), atBid.basis().atAsk());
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

    @Test void readsFromTheFiguresWhichPriceTheBrokerValuedWith() {
        // The broker sends binary fractions: 250 × 2.40 arrives as 599.9999999999999.
        PositionValuation atBid = valuation.value(position("SYN-W", "250", "2", "599.9999999999999"), "EUR",
                instrument("SYN-W", "1"), listing("SYN-W", "EUR", null),
                bidAsk("SYN-W", "EUR", "2.41", "2.40", "2.42"), NOW);
        PositionValuation.Basis basis = atBid.basisIfKnown().orElseThrow();
        assertEquals(java.util.Set.of(PositionValuation.BasisPrice.BID), basis.matches());
        assertEquals(0, new BigDecimal("2.4").compareTo(basis.unitPrice()));
        assertEquals(new BigDecimal("600.00"), basis.atBid());
        assertEquals(new BigDecimal("602.50"), basis.atMid());
        assertEquals(new BigDecimal("605.00"), basis.atAsk());

        PositionValuation atMid = valuation.value(position("SYN-W", "250", "2", "602.5"), "EUR",
                instrument("SYN-W", "1"), listing("SYN-W", "EUR", null),
                bidAsk("SYN-W", "EUR", "2.42", "2.40", "2.42"), NOW);
        assertEquals(java.util.Set.of(PositionValuation.BasisPrice.MID), atMid.basisIfKnown().orElseThrow().matches());

        PositionValuation elsewhere = valuation.value(position("SYN-W", "250", "2", "590"), "EUR",
                instrument("SYN-W", "1"), listing("SYN-W", "EUR", null),
                bidAsk("SYN-W", "EUR", "2.41", "2.40", "2.42"), NOW);
        assertTrue(elsewhere.basisIfKnown().orElseThrow().matches().isEmpty(), "no price of this listing fits");
        assertEquals(0, new BigDecimal("2.36").compareTo(elsewhere.basisIfKnown().orElseThrow().unitPrice()));
    }

    @Test void namesNoPriceOfAnotherCurrencyAndNoneForACalculatedValue() {
        PositionValuation dollars = valuation.value(position("SYN-U", "10", "5", "60"), "EUR",
                instrument("SYN-U", "1"), listing("SYN-U", "USD", null),
                bidAsk("SYN-U", "USD", "6", "6", "6"), NOW);
        assertTrue(dollars.basisIfKnown().orElseThrow().matches().isEmpty());
        assertNull(dollars.basisIfKnown().orElseThrow().atBid());

        PositionValuation calculated = valuation.value(position("SYN-C", "10", "5", null), "EUR",
                instrument("SYN-C", "1"), listing("SYN-C", "EUR", null),
                bidAsk("SYN-C", "EUR", "6", "6", "6"), NOW);
        assertTrue(calculated.basisIfKnown().isEmpty());
    }

    private static MarketDataSnapshot bidAsk(String id, String currency, String last, String bid, String ask) {
        return new MarketDataSnapshot(listing(id, currency, null), "realtime",
                Optional.of(new MarketDataSnapshot.Quote(decimal(last), null, NOW)),
                Optional.of(new MarketDataSnapshot.Quote(decimal(bid), null, NOW)),
                Optional.of(new MarketDataSnapshot.Quote(decimal(ask), null, NOW)),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NOW);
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
