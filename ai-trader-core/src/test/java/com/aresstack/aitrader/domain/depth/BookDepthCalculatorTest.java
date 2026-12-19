package com.aresstack.aitrader.domain.depth;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class BookDepthCalculatorTest {
    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static void assertValue(String expected, BigDecimal actual) {
        assertEquals(0, d(expected).compareTo(actual), () -> "expected " + expected + " but was " + actual);
    }

    @Test void documentedExampleWithUnpricedLine() {
        // docs/domain/order-book.md, synthetic ask side
        List<DepthRow> rows = BookDepthCalculator.rows(BookSide.ASK, List.of(
                BookEntry.priced(BookSide.ASK, d("101"), d("200")),
                BookEntry.unpriced(BookSide.ASK, d("50")),
                BookEntry.priced(BookSide.ASK, d("100"), d("100"))));
        assertTrue(rows.get(0).entry().unpriced());
        assertValue("50", rows.get(0).cumulativeSize());
        assertTrue(rows.get(0).cumulativePrice().isEmpty());
        assertValue("150", rows.get(1).cumulativeSize());
        assertValue("100", rows.get(1).cumulativePrice().orElseThrow());
        assertValue("350", rows.get(2).cumulativeSize());
        // (100*100 + 101*200 + 50*101) / 350
        BigDecimal expected = d("35250").divide(d("350"), java.math.MathContext.DECIMAL64);
        assertValue(expected.toPlainString(), rows.get(2).cumulativePrice().orElseThrow());
        assertEquals("100.7142857143", rows.get(2).cumulativePrice().orElseThrow()
                .setScale(10, java.math.RoundingMode.HALF_UP).toPlainString());
    }

    @Test void bidsBestFirstAsksBestFirst() {
        List<BookEntry> bids = BookDepthCalculator.sort(BookSide.BID, List.of(
                BookEntry.priced(BookSide.BID, d("9.98"), d("1")),
                BookEntry.priced(BookSide.BID, d("10.00"), d("1")),
                BookEntry.unpriced(BookSide.BID, d("5")),
                BookEntry.priced(BookSide.BID, d("9.99"), d("1"))));
        assertEquals(List.of(Optional.empty(), Optional.of(d("10.00")), Optional.of(d("9.99")), Optional.of(d("9.98"))),
                bids.stream().map(BookEntry::price).toList());
        List<BookEntry> asks = BookDepthCalculator.sort(BookSide.ASK, List.of(
                BookEntry.priced(BookSide.ASK, d("10.03"), d("1")),
                BookEntry.priced(BookSide.ASK, d("10.01"), d("1")),
                BookEntry.priced(BookSide.ASK, d("10.02"), d("1"))));
        assertEquals(List.of(d("10.01"), d("10.02"), d("10.03")),
                asks.stream().map(entry -> entry.price().orElseThrow()).toList());
    }

    @Test void equalPricesByMarketMakerThenLargerSize() {
        List<BookEntry> sorted = BookDepthCalculator.sort(BookSide.BID, List.of(
                BookEntry.priced(BookSide.BID, d("10"), d("1")).withMarketMaker("B"),
                BookEntry.priced(BookSide.BID, d("10"), d("1")),
                BookEntry.priced(BookSide.BID, d("10"), d("7")),
                BookEntry.priced(BookSide.BID, d("10"), d("2")).withMarketMaker("A")));
        assertEquals(List.of("", "", "A", "B"), sorted.stream().map(e -> e.marketMaker().orElse("")).toList());
        assertValue("7", sorted.get(0).size());
    }

    @Test void zeroSizeLinesAddNothingButShowTheirPriceForUnpricedVolume() {
        List<DepthRow> rows = BookDepthCalculator.rows(BookSide.BID, List.of(
                BookEntry.unpriced(BookSide.BID, d("10")),
                BookEntry.priced(BookSide.BID, d("20"), d("0"))));
        assertValue("10", rows.get(1).cumulativeSize());
        // M valued at the line's price: (0 + 10 * 20) / 10
        assertValue("20", rows.get(1).cumulativePrice().orElseThrow());
    }

    @Test void emptyTotalHasNoPrice() {
        List<DepthRow> rows = BookDepthCalculator.rows(BookSide.ASK, List.of(
                BookEntry.priced(BookSide.ASK, d("5"), d("0"))));
        assertValue("0", rows.get(0).cumulativeSize());
        assertTrue(rows.get(0).cumulativePrice().isEmpty());
        assertTrue(BookDepthCalculator.rows(BookSide.ASK, List.of()).isEmpty());
    }

    @Test void severalLimitLinesWeightedAverage() {
        List<DepthRow> rows = BookDepthCalculator.rows(BookSide.BID, List.of(
                BookEntry.priced(BookSide.BID, d("10"), d("100")),
                BookEntry.priced(BookSide.BID, d("9"), d("300"))));
        assertValue("10", rows.get(0).cumulativePrice().orElseThrow());
        assertValue("9.25", rows.get(1).cumulativePrice().orElseThrow());
        assertValue("400", rows.get(1).cumulativeSize());
    }

    @Test void negativePricesSortNumerically() {
        List<BookEntry> asks = BookDepthCalculator.sort(BookSide.ASK, List.of(
                BookEntry.priced(BookSide.ASK, d("1"), d("1")),
                BookEntry.priced(BookSide.ASK, d("-2"), d("1"))));
        assertValue("-2", asks.get(0).price().orElseThrow());
    }

    @Test void rejectsEntriesOfTheOtherSide() {
        assertThrows(IllegalArgumentException.class, () -> BookDepthCalculator.sort(BookSide.BID,
                List.of(BookEntry.priced(BookSide.ASK, d("1"), d("1")))));
        assertThrows(IllegalArgumentException.class, () -> BookEntry.priced(BookSide.BID, d("1"), d("-1")));
    }
}
