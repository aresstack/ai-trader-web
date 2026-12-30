package com.aresstack.aitrader.application.depth;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.DepthRow;
import com.aresstack.aitrader.domain.depth.MarketDepth;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;

/**
 * An order book as people look at it: one step per price with everything that waits there, how long its bar is beside the
 * others, and which one stands out. The provider's lines may share a price and may be empty; the steps never do.
 *
 * @param bids the buyers, the best price first; orders without a limit stand before it
 * @param asks the sellers, the best price first; orders without a limit stand before it
 * @param at   when the book was last changed
 */
public record DepthPicture(Listing listing, List<Step> bids, List<Step> asks, Optional<Instant> at) {
    /** A step stands out from this many times the size of the middle one on. */
    private static final BigDecimal LARGE = BigDecimal.valueOf(3);
    /** Among fewer steps nothing can be told to be usual. */
    private static final int ENOUGH = 6;

    /**
     * Everything that waits at one price.
     *
     * @param price   empty for orders without a limit
     * @param size    pieces at this price, more than none
     * @param sum     pieces from the best price up to and including this one
     * @param average average price of the pieces up to and including this one; empty for orders without a limit
     * @param orders  how many orders stand behind it, where the exchange says so
     * @param time    when it last changed, where the exchange says so
     * @param share   its size against the largest step of both sides, more than 0 and at most 1
     * @param large   whether it stands out from the others
     */
    public record Step(BookSide side, Optional<BigDecimal> price, BigDecimal size, BigDecimal sum, Optional<BigDecimal> average,
                       OptionalInt orders, Optional<Instant> time, double share, boolean large) {
        public Step {
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(size, "size");
            Objects.requireNonNull(sum, "sum");
        }

        private Step beside(BigDecimal largest, BigDecimal from) {
            return new Step(side, price, size, sum, average, orders, time, size.divide(largest, MathContext.DECIMAL32).doubleValue(),
                    from != null && price.isPresent() && size.compareTo(from) >= 0);
        }
    }

    public DepthPicture {
        Objects.requireNonNull(listing, "listing");
        bids = List.copyOf(bids);
        asks = List.copyOf(asks);
        at = at == null ? Optional.empty() : at;
    }

    public static DepthPicture of(MarketDepth depth) {
        List<Step> bids = steps(BookSide.BID, depth.bids()), asks = steps(BookSide.ASK, depth.asks());
        BigDecimal largest = Stream.concat(bids.stream(), asks.stream()).map(Step::size).max(BigDecimal::compareTo).orElse(BigDecimal.ONE);
        List<BigDecimal> sizes = Stream.concat(bids.stream(), asks.stream()).filter(step -> step.price().isPresent()).map(Step::size).sorted().toList();
        BigDecimal from = sizes.size() < ENOUGH ? null : sizes.get((sizes.size() - 1) / 2).multiply(LARGE);
        return new DepthPicture(depth.listing(), bids.stream().map(step -> step.beside(largest, from)).toList(),
                asks.stream().map(step -> step.beside(largest, from)).toList(), depth.receivedAt());
    }

    /** The provider's lines are in order already, so those with the same price follow each other. */
    private static List<Step> steps(BookSide side, List<DepthRow> rows) {
        List<Step> steps = new ArrayList<>();
        int from = 0;
        while (from < rows.size()) {
            int to = from + 1;
            while (to < rows.size() && samePrice(rows.get(from).entry(), rows.get(to).entry())) to++;
            List<DepthRow> same = rows.subList(from, to);
            BigDecimal size = same.stream().map(row -> row.entry().size()).reduce(BigDecimal.ZERO, BigDecimal::add);
            DepthRow last = same.getLast();
            if (size.signum() > 0) {
                steps.add(new Step(side, last.entry().price(), size, last.cumulativeSize(), last.cumulativePrice(), orders(same),
                        same.stream().flatMap(row -> row.entry().time().stream()).max(Instant::compareTo), 1, false));
            }
            from = to;
        }
        return steps;
    }

    private static boolean samePrice(BookEntry one, BookEntry other) {
        return one.unpriced() == other.unpriced() && (one.unpriced() || one.price().get().compareTo(other.price().get()) == 0);
    }

    /** Known only when every line says it. */
    private static OptionalInt orders(List<DepthRow> rows) {
        return rows.stream().allMatch(row -> row.entry().orderCount().isPresent())
                ? OptionalInt.of(rows.stream().mapToInt(row -> row.entry().orderCount().getAsInt()).sum()) : OptionalInt.empty();
    }

    public List<Step> side(BookSide side) {
        return side == BookSide.BID ? bids : asks;
    }

    public boolean isEmpty() {
        return bids.isEmpty() && asks.isEmpty();
    }

    /** The best step with a price on one side. */
    public Optional<Step> best(BookSide side) {
        return side(side).stream().filter(step -> step.price().isPresent()).findFirst();
    }

    /** The gap between the best prices of both sides; empty while one is missing or they cross, as before an auction. */
    public Optional<BigDecimal> gap() {
        Optional<BigDecimal> bid = best(BookSide.BID).flatMap(Step::price), ask = best(BookSide.ASK).flatMap(Step::price);
        return bid.isEmpty() || ask.isEmpty() || ask.get().compareTo(bid.get()) < 0 ? Optional.empty() : Optional.of(ask.get().subtract(bid.get()));
    }

    /** How much of everything shown is wanted by buyers, 0 to 1; empty while one side has nobody. */
    public Optional<Double> demand() {
        if (bids.isEmpty() || asks.isEmpty()) return Optional.empty();
        double buyers = bids.getLast().sum().doubleValue(), sellers = asks.getLast().sum().doubleValue();
        return Optional.of(buyers / (buyers + sellers));
    }
}
