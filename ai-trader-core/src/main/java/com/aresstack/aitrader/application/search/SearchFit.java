package com.aresstack.aitrader.application.search;

/**
 * How well an instrument fits what was typed; the smaller, the better.
 *
 * @param tier     kind of agreement
 * @param distance finer order inside a tier: words that are missing, typing errors, left-out umlaut dots
 */
record SearchFit(Tier tier, int distance) implements Comparable<SearchFit> {
    enum Tier {
        /** ISIN, WKN or provider id is exactly what was typed. */
        NUMBER,
        /** The name, a short name or the ticker is exactly what was typed: "DAX", "VW", "AAPL". */
        FULL,
        /** Only legal form or share class differ: "Siemens" and "Siemens AG". */
        NAME,
        /** Every word typed is a whole word of the name: "deutsche bank" in "Deutsche Bank Pfandbrief". */
        WORDS,
        /** Every word typed begins a word of the name: "rhein" and "Rheinmetall". */
        BEGINNINGS,
        /** What was typed stands somewhere inside the name. */
        INSIDE,
        /** The name differs by a typing error only. */
        SIMILAR,
        /** Some of the words agree. */
        PARTLY,
        /** Nothing in common; the provider alone knows why it listed it. */
        NONE
    }

    static final SearchFit NONE = new SearchFit(Tier.NONE, 0);

    static SearchFit of(Tier tier) {
        return new SearchFit(tier, 0);
    }

    SearchFit atBest(Tier limit) {
        return tier.compareTo(limit) < 0 ? new SearchFit(limit, distance) : this;
    }

    boolean better(SearchFit other) {
        return compareTo(other) < 0;
    }

    boolean atLeast(Tier wanted) {
        return tier.compareTo(wanted) <= 0;
    }

    @Override public int compareTo(SearchFit other) {
        int byTier = tier.compareTo(other.tier);
        return byTier != 0 ? byTier : Integer.compare(distance, other.distance);
    }
}
