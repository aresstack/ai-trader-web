package com.aresstack.aitrader.domain.depth;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Stateless ordering and accumulation of one book side.
 *
 * <p>Order: unpriced entries first, then the best price (highest bid, lowest ask); equal prices
 * by market maker, then larger size first. This follows the legacy client's comparator.
 *
 * <p>Accumulation follows the formula shared by the legacy and the web client (see
 * docs/domain/order-book.md): unpriced quantity M and priced quantity L with weighted price P_L
 * are summed separately; the cumulative size is Q = M + L and the cumulative price is
 * (L * P_L + M * line price) / Q. Priced lines with size zero add nothing to L. Where the legacy
 * client shows 0 for a missing price (Q = 0 or an unpriced line), the result here is empty.
 */
public final class BookDepthCalculator {
    private static final MathContext PRECISION = MathContext.DECIMAL64;

    private BookDepthCalculator() {
    }

    public static Comparator<BookEntry> order(BookSide side) {
        Comparator<BookEntry> byPrice = (left, right) -> {
            if (left.unpriced() || right.unpriced()) {
                return Boolean.compare(right.unpriced(), left.unpriced());
            }
            int cmp = left.price().get().compareTo(right.price().get());
            return side == BookSide.BID ? -cmp : cmp;
        };
        return byPrice
                .thenComparing(entry -> entry.marketMaker().orElse(""))
                .thenComparing(BookEntry::size, Comparator.reverseOrder());
    }

    public static List<BookEntry> sort(BookSide side, Collection<BookEntry> entries) {
        List<BookEntry> sorted = new ArrayList<>(entries.size());
        for (BookEntry entry : entries) {
            if (entry.side() != side) throw new IllegalArgumentException("Entry belongs to the other book side.");
            sorted.add(entry);
        }
        sorted.sort(order(side));
        return List.copyOf(sorted);
    }

    /** Accumulate an already ordered side. */
    public static List<DepthRow> cumulate(List<BookEntry> ordered) {
        List<DepthRow> rows = new ArrayList<>(ordered.size());
        BigDecimal marketSize = BigDecimal.ZERO;
        BigDecimal limitSize = BigDecimal.ZERO;
        BigDecimal limitNotional = BigDecimal.ZERO;
        for (BookEntry entry : ordered) {
            if (entry.unpriced()) {
                marketSize = marketSize.add(entry.size());
            } else if (entry.size().signum() != 0) {
                limitSize = limitSize.add(entry.size());
                limitNotional = limitNotional.add(entry.price().get().multiply(entry.size()));
            }
            BigDecimal total = marketSize.add(limitSize);
            Optional<BigDecimal> price = Optional.empty();
            if (total.signum() != 0 && !entry.unpriced()) {
                BigDecimal notional = limitNotional.add(marketSize.multiply(entry.price().get()));
                price = Optional.of(notional.divide(total, PRECISION));
            }
            rows.add(new DepthRow(entry, total, price));
        }
        return List.copyOf(rows);
    }

    public static List<DepthRow> rows(BookSide side, Collection<BookEntry> entries) {
        return cumulate(sort(side, entries));
    }
}
