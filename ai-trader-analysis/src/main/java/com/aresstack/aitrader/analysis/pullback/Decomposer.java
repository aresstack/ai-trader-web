package com.aresstack.aitrader.analysis.pullback;

import com.aresstack.aitrader.domain.pullback.PullbackParts;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Splits a fall into what came from the market, what comparable stocks lost beyond it, and what is
 * left for the company itself. How strongly the stock follows the others is measured over the year
 * before the fall, so the fall itself does not blur the measure.
 */
final class Decomposer {
    /** Sessions the measures are taken from. */
    static final int SESSIONS = 250;
    /** With fewer common sessions a stock is taken to move like its market. */
    static final int ENOUGH = 60;
    /** A single jump of a stock must not decide how it follows the market. */
    private static final double CLIP = 0.1;
    private static final double MOST_BETA = 3;
    private static final double MOST_FOLLOWED = 1.5;
    /** Comparable stocks of the same sector. */
    static final int PEERS = 12;
    static final int FEWEST_PEERS = 3;
    /** How closely stocks have to move together beyond the market before they count as comparable without a known sector. */
    private static final double ALIKE = 0.45;
    private static final int ALIKE_PEERS = 8;
    private static final int NAMED = 3;

    /** A stock that may be compared with; {@code sector} is empty when unknown. */
    record Peer(String name, String sector, PriceBars bars) { }

    private final PriceBars market;
    private final String marketName;
    /** Per stock the positions of its days in the market's bars; they are asked for by every row of a list. */
    private final Map<PriceBars, int[]> aligned = Collections.synchronizedMap(new WeakHashMap<>());

    Decomposer(PriceBars market, String marketName) {
        this.market = market;
        this.marketName = marketName;
    }

    PriceBars market() {
        return market;
    }

    String marketName() {
        return marketName;
    }

    /** For each bar of the stock the position of the market's bar of that day; -1 before its first. */
    int[] days(PriceBars stock) {
        return aligned.computeIfAbsent(stock, market::alignedTo);
    }

    /**
     * @param withheld part of the fall that is no loss, in percentage points (a dividend); it is taken out first
     */
    PullbackParts split(PriceBars stock, Fall fall, String sector, List<Peer> others, double withheld) {
        double total = fall.percent() - withheld;
        int[] days = days(stock);
        double beta = beta(stock, days, fall.from());
        double moved = moved(days, fall.from(), fall.to());
        double fromMarket = beta * moved * 100;
        Peers peers = peers(stock, days, beta, fall.from(), sector, others);
        if (peers == null) return new PullbackParts(total, fromMarket, marketName, null, "", total - fromMarket, beta);
        double fromSector = peers.followed * beyondMarket(stock, fall, peers.chosen) * 100;
        return new PullbackParts(total, fromMarket, marketName, fromSector, peers.name, total - fromMarket - fromSector, beta);
    }

    /** What the market did over the same days, as a share; 0 while it is unknown. */
    double moved(int[] days, int from, int to) {
        return days[from] < 0 || days[to] < 0 ? 0 : market.change(days[from], days[to]);
    }

    /** How strongly the stock follows the market, from the sessions before the given bar; pulled a little towards 1. */
    double beta(PriceBars stock, int[] days, int until) {
        double sumX = 0, sumY = 0, sumXX = 0, sumXY = 0;
        int count = 0;
        for (int i = Math.max(1, until - SESSIONS + 1); i <= until; i++) {
            if (days[i - 1] < 0 || days[i] == days[i - 1]) continue;
            double x = market.change(days[i - 1], days[i]);
            double y = clip(stock.change(i - 1, i));
            sumX += x;
            sumY += y;
            sumXX += x * x;
            sumXY += x * y;
            count++;
        }
        double spread = sumXX - sumX * sumX / Math.max(1, count);
        if (count < ENOUGH || spread <= 0) return 1;
        double slope = (sumXY - sumX * sumY / count) / spread;
        return Math.max(0, Math.min(MOST_BETA, 0.33 + 0.67 * slope));
    }

    // ---- comparable stocks

    private record Chosen(Peer peer, double beta, int[] days) { }

    /** @param followed how much of what the comparable stocks do beyond the market this one usually does too */
    private record Peers(List<Chosen> chosen, String name, double followed) { }

    private record Rated(Chosen chosen, double alike, double[] beyond) { }

    private Peers peers(PriceBars stock, int[] days, double beta, int until, String sector, List<Peer> others) {
        double[] own = beyond(stock, days, beta, stock, until);
        if (own == null) return null;
        boolean known = !sector.isEmpty() && others.stream().filter(peer -> peer.sector().equals(sector)).count() >= FEWEST_PEERS;
        List<Rated> rated = new ArrayList<>();
        for (Peer peer : others) {
            if (peer.bars() == stock || known && !peer.sector().equals(sector)) continue;
            int there = peer.bars().at(stock.epoch(until));
            if (there < ENOUGH) continue;
            int[] peerDays = days(peer.bars());
            double peerBeta = beta(peer.bars(), peerDays, there);
            double[] beyond = beyond(peer.bars(), peerDays, peerBeta, stock, until);
            if (beyond == null) continue;
            double alike = correlation(own, beyond);
            if (known || alike >= ALIKE) rated.add(new Rated(new Chosen(peer, peerBeta, peerDays), alike, beyond));
        }
        rated.sort(Comparator.comparingDouble(Rated::alike).reversed());
        List<Rated> closest = rated.subList(0, Math.min(rated.size(), known ? PEERS : ALIKE_PEERS));
        if (closest.size() < FEWEST_PEERS) return null;
        double[] together = new double[own.length];
        for (Rated each : closest) for (int i = 0; i < together.length; i++) together[i] += each.beyond()[i] / closest.size();
        String name = known ? sector : "ähnliche Werte: " + String.join(", ", closest.stream().limit(NAMED).map(each -> each.chosen().peer().name()).toList());
        return new Peers(closest.stream().map(Rated::chosen).toList(), name, Math.max(0, Math.min(MOST_FOLLOWED, slope(together, own))));
    }

    /** What a stock did beyond its market on each session of the reference stock before the given bar; null when it has too short a history. */
    private double[] beyond(PriceBars stock, int[] days, double beta, PriceBars reference, int until) {
        int from = Math.max(1, until - SESSIONS + 1);
        double[] values = new double[until - from + 1];
        if (values.length < ENOUGH) return null;
        boolean self = stock == reference;
        int at = self ? from - 1 : stock.at(reference.epoch(from - 1));
        int missing = 0;
        for (int i = from; i <= until; i++) {
            int next = at;
            if (self) next = i;
            else while (next + 1 < stock.size() && stock.epoch(next + 1) <= reference.epoch(i)) next++;
            if (at < 0 || next == at || days[at] < 0) missing++;
            else values[i - from] = clip(stock.change(at, next)) - beta * market.change(days[at], days[next]);
            at = next;
        }
        return missing > values.length / 4 ? null : values;
    }

    /** The middle of what the comparable stocks did beyond the market during the fall; one of them may have had news of its own. */
    private double beyondMarket(PriceBars stock, Fall fall, List<Chosen> chosen) {
        double[] values = chosen.stream().mapToDouble(each -> {
            PriceBars bars = each.peer().bars();
            int from = bars.at(stock.epoch(fall.from()));
            int to = bars.at(stock.epoch(fall.to()));
            return from < 0 || to <= from ? Double.NaN : bars.change(from, to) - each.beta() * moved(each.days(), from, to);
        }).filter(value -> !Double.isNaN(value)).sorted().toArray();
        return median(values);
    }

    static double median(double[] sorted) {
        if (sorted.length == 0) return 0;
        int middle = sorted.length / 2;
        return sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }

    private static double clip(double change) {
        return Math.max(-CLIP, Math.min(CLIP, change));
    }

    private static double slope(double[] x, double[] y) {
        double meanX = Arrays.stream(x).average().orElse(0), meanY = Arrays.stream(y).average().orElse(0);
        double both = 0, square = 0;
        for (int i = 0; i < x.length; i++) {
            both += (x[i] - meanX) * (y[i] - meanY);
            square += (x[i] - meanX) * (x[i] - meanX);
        }
        return square == 0 ? 0 : both / square;
    }

    private static double correlation(double[] x, double[] y) {
        double meanX = Arrays.stream(x).average().orElse(0), meanY = Arrays.stream(y).average().orElse(0);
        double both = 0, squareX = 0, squareY = 0;
        for (int i = 0; i < x.length; i++) {
            both += (x[i] - meanX) * (y[i] - meanY);
            squareX += (x[i] - meanX) * (x[i] - meanX);
            squareY += (y[i] - meanY) * (y[i] - meanY);
        }
        return squareX == 0 || squareY == 0 ? 0 : both / Math.sqrt(squareX * squareY);
    }
}
