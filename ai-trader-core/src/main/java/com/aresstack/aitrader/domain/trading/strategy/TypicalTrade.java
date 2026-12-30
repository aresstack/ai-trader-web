package com.aresstack.aitrader.domain.trading.strategy;

import com.aresstack.aitrader.domain.Candle;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * How the purchases of a strategy usually went at one security, measured on the finished ones. It gives a plan that
 * follows the strategy its stop, its target and its holding time: not thought up, but the way it went before.
 *
 * @param winners purchases that were sold higher than they were bought
 * @param days    trading days a purchase was held, the one in the middle of all of them
 * @param rise    how far the price had risen when a winner was sold, the one in the middle, as a fraction
 * @param dip     how far a winner was below its purchase price at worst; four out of five never were further, as a fraction
 */
public record TypicalTrade(int winners, int days, double rise, double dip) {
    /** Fewer winners than this have nothing in common yet. */
    private static final int FEWEST = 5;
    private static final double MOST_WINNERS = 0.8;

    /**
     * @param bars the finished days the trial was made with, oldest first
     * @return empty with too few winners to speak of a habit
     */
    public static Optional<TypicalTrade> of(StrategyTrial trial, List<Candle> bars) {
        Map<Instant, Integer> places = new HashMap<>();
        for (int i = 0; i < bars.size(); i++) places.put(bars.get(i).time(), i);
        List<Double> held = new ArrayList<>(), rises = new ArrayList<>(), dips = new ArrayList<>();
        for (ReviewTrade trade : trial.trades()) {
            Integer bought = places.get(trade.boughtAt()), sold = trade.open() ? null : places.get(trade.soldAt());
            if (bought == null || sold == null) continue;
            held.add((double) Math.max(1, sold - bought));
            double paid = trade.buyPrice().doubleValue(), got = trade.sellPrice().doubleValue(), low = paid;
            if (got <= paid) continue;
            // It is sold with the opening of its last day, so what came after that no longer hurt.
            for (int i = bought; i < sold; i++) low = Math.min(low, bars.get(i).low().doubleValue());
            rises.add(got / paid - 1);
            dips.add(1 - low / paid);
        }
        if (rises.size() < FEWEST) return Optional.empty();
        return Optional.of(new TypicalTrade(rises.size(), (int) Math.round(at(held, 0.5)), at(rises, 0.5), at(dips, MOST_WINNERS)));
    }

    /** The value that a part of all of them do not exceed. */
    private static double at(List<Double> values, double part) {
        Collections.sort(values);
        return values.get(Math.max(0, (int) Math.ceil(part * values.size()) - 1));
    }
}
