package com.aresstack.aitrader.application.timesales;

import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.TradeTick;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * Bid and ask of a venue for as long as somebody has been watching it, to tell at which of both a trade happened: who wants to
 * buy at once pays the ask, who wants to sell at once takes the bid. Thread-safe.
 */
public final class QuoteTrail {
    private static final int KEPT = 20_000;

    /** Without prices where nobody was watching from this moment on. */
    private record Step(Instant time, BigDecimal bid, BigDecimal ask) {
        private boolean same(BigDecimal otherBid, BigDecimal otherAsk) {
            return bid != null && bid.compareTo(otherBid) == 0 && ask.compareTo(otherAsk) == 0;
        }
    }

    private final List<Step> steps = new ArrayList<>();

    public synchronized void add(MarketDataSnapshot quote) {
        if (quote.bid().isEmpty() || quote.ask().isEmpty()) return;
        MarketDataSnapshot.Quote bid = quote.bid().get(), ask = quote.ask().get();
        // A price of zero stands for orders without a limit, and in an auction the two may cross.
        if (bid.price().signum() <= 0 || ask.price().compareTo(bid.price()) <= 0 || bid.time() == null || ask.time() == null) return;
        Instant time = ask.time().isAfter(bid.time()) ? ask.time() : bid.time();
        Step last = steps.isEmpty() ? null : steps.getLast();
        if (last != null && (!time.isAfter(last.time()) || last.same(bid.price(), ask.price()))) return;
        if (steps.size() == KEPT) steps.subList(0, KEPT / 2).clear();
        steps.add(new Step(time, bid.price(), ask.price()));
    }

    /** The line broke: what was seen last tells nothing about the trades that follow, until the next quote. */
    public synchronized void interrupted() {
        if (!steps.isEmpty() && steps.getLast().bid() != null) steps.add(new Step(steps.getLast().time().plusMillis(1), null, null));
    }

    /** The side a trade was closer to; unknown when nothing was seen before it, or in the very middle. */
    public synchronized TradeSide side(TradeTick trade) {
        int from = 0, to = steps.size();
        // A quote of the same moment may already be the answer to the trade.
        while (from < to) {
            int middle = (from + to) >>> 1;
            if (steps.get(middle).time().isBefore(trade.time())) from = middle + 1;
            else to = middle;
        }
        if (from == 0) return TradeSide.UNKNOWN;
        Step before = steps.get(from - 1);
        if (before.bid() == null) return TradeSide.UNKNOWN;
        int above = trade.price().add(trade.price()).compareTo(before.bid().add(before.ask()));
        return above > 0 ? TradeSide.BUYER : above < 0 ? TradeSide.SELLER : TradeSide.UNKNOWN;
    }
}
