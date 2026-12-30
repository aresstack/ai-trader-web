package com.aresstack.aitrader.analysis.contribution;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Weights of the members at one point of the series, as decimal fractions of the index.
 *
 * <p>The weights are taken as they are: members without a weight stay without one, and the sum
 * is never scaled up to 100 %. What the known weights do not explain shows as the difference to
 * the observed index.
 *
 * @param weights      member id to weight (0.10 = 10 %)
 * @param anchorColumn the column at whose close the weights hold; negative for the last column
 * @param quality      whether the weights are published by the index provider or estimated
 * @param source       where they come from, in the reader's words
 * @param asOf         date of the weights; null when unknown
 */
public record IndexWeights(Map<String, Double> weights, int anchorColumn, Quality quality, String source, Instant asOf) {
    public enum Quality {
        /** Published by the index provider for the anchor date. */
        PUBLISHED,
        /** Derived from other figures, e.g. market capitalisation; not the provider's weights. */
        ESTIMATED
    }

    public IndexWeights {
        weights = Map.copyOf(Objects.requireNonNull(weights, "weights"));
        Objects.requireNonNull(quality, "quality");
        source = source == null ? "" : source;
    }

    public double sum() {
        return weights.values().stream().mapToDouble(Double::doubleValue).sum();
    }

    /**
     * Capitalisation weighting: each member's share of the capitalisation of the members that
     * have one. An estimate unless the figures are the provider's free-float capitalisations.
     */
    public static IndexWeights byCapitalisation(Map<String, Double> capitalisations, Quality quality, String source, Instant asOf) {
        double total = 0;
        for (double value : capitalisations.values()) if (value > 0 && !Double.isNaN(value)) total += value;
        Map<String, Double> weights = new LinkedHashMap<>();
        if (total > 0) {
            for (Map.Entry<String, Double> entry : capitalisations.entrySet()) {
                if (entry.getValue() > 0 && !Double.isNaN(entry.getValue())) weights.put(entry.getKey(), entry.getValue() / total);
            }
        }
        return new IndexWeights(weights, -1, quality, source, asOf);
    }

    /** Price weighting with the prices at the last column, member id to price, all in one currency. */
    public static IndexWeights byPrice(Map<String, Double> prices, String source) {
        return byCapitalisation(prices, Quality.ESTIMATED, source, null);
    }

    /**
     * Price weighting (e.g. Dow Jones Industrial Average): the weight is the share of the price sum at the anchor.
     * The prices have to be in one currency.
     */
    public static IndexWeights byPrice(java.util.List<MemberSeries> members, int column, String source) {
        double total = 0;
        Map<String, Double> prices = new LinkedHashMap<>();
        for (MemberSeries member : members) {
            int at = column < 0 ? member.closes().length - 1 : column;
            if (at < 0 || at >= member.closes().length) continue;
            double price = member.closes()[at];
            if (Double.isNaN(price) || price <= 0) continue;
            prices.put(member.id(), price);
            total += price;
        }
        Map<String, Double> weights = new LinkedHashMap<>();
        for (Map.Entry<String, Double> entry : prices.entrySet()) weights.put(entry.getKey(), entry.getValue() / total);
        return new IndexWeights(weights, column, Quality.ESTIMATED, source, null);
    }
}
