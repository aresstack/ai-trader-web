package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfPositions;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The largest positions of several funds laid side by side, so that somebody who buys two of them sees whether he gets the same
 * companies twice.
 *
 * @param lines  every company that is among the largest of at least one fund, the heaviest first
 * @param shared how many of them all funds with known positions have among their largest; 0 for a single fund
 * @param known  how many funds have known positions
 */
public record SharedPositions(List<Line> lines, int shared, int known) {
    /** @param weights one value per fund in percent; NaN where the company is not among the fund's largest */
    public record Line(String isin, String name, double[] weights) {
        /** The largest weight in any of the funds. */
        public double heaviest() {
            return Arrays.stream(weights).filter(weight -> !Double.isNaN(weight)).max().orElse(0);
        }

        /** In how many funds it is among the largest. */
        public int funds() {
            return (int) Arrays.stream(weights).filter(weight -> !Double.isNaN(weight)).count();
        }
    }

    /** @param funds what is inside each fund; empty where nobody knows */
    public static SharedPositions of(List<Optional<EtfPositions.Holdings>> funds) {
        // By name: the same company can be held through different papers, e.g. a share from Taiwan and its American certificate.
        Map<String, Line> lines = new LinkedHashMap<>();
        for (int fund = 0; fund < funds.size(); fund++) {
            if (funds.get(fund).isEmpty()) continue;
            for (EtfPositions.Position position : funds.get(fund).get().largest()) {
                Line line = lines.computeIfAbsent(position.name(), name -> {
                    double[] weights = new double[funds.size()];
                    Arrays.fill(weights, Double.NaN);
                    return new Line(position.isin(), name, weights);
                });
                line.weights()[fund] = position.weight();
            }
        }
        int known = (int) funds.stream().filter(Optional::isPresent).count();
        List<Line> sorted = new ArrayList<>(lines.values());
        sorted.sort(Comparator.comparingDouble(Line::heaviest).reversed());
        return new SharedPositions(List.copyOf(sorted), known < 2 ? 0 : (int) sorted.stream().filter(line -> line.funds() == known).count(), known);
    }
}
