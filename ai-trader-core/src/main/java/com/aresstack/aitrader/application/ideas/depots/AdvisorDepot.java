package com.aresstack.aitrader.application.ideas.depots;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * The play money of one advisor. All amounts in euros.
 *
 * @param cash   what is not invested
 * @param trades every purchase, the latest first
 * @param course what the depot was worth at the end of each day
 */
public record AdvisorDepot(String advisor, double cash, List<DepotTrade> trades, List<DepotPoint> course) {
    public AdvisorDepot {
        trades = List.copyOf(trades);
        course = List.copyOf(course);
    }

    public double value() {
        return cash + open().stream().mapToDouble(DepotTrade::worth).sum();
    }

    /** Gain or loss since the beginning, in percent. */
    public double percent() {
        return (value() / AdvisorDepots.START - 1) * 100;
    }

    public List<DepotTrade> open() {
        return trades.stream().filter(DepotTrade::open).toList();
    }

    /** What was sold, the latest sale first. */
    public List<DepotTrade> sold() {
        return trades.stream().filter(trade -> !trade.open()).sorted(Comparator.comparing(DepotTrade::day).reversed()).toList();
    }

    /** How many of the sales ended with a gain after fees. */
    public int gains() {
        return (int) trades.stream().filter(trade -> !trade.open() && trade.result() > 0).count();
    }

    /** What earned most, sold or not; empty when nothing earned anything. */
    public Optional<DepotTrade> best() {
        return trades.stream().max(Comparator.comparingDouble(DepotTrade::result)).filter(trade -> trade.result() > 0);
    }

    /** What cost most, sold or not; empty when nothing lost anything. */
    public Optional<DepotTrade> worst() {
        return trades.stream().min(Comparator.comparingDouble(DepotTrade::result)).filter(trade -> trade.result() < 0);
    }
}
