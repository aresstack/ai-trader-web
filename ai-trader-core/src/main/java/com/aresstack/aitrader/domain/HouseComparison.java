package com.aresstack.aitrader.domain;

import java.util.List;

/**
 * The research houses side by side, as far as a provider compares them.
 *
 * @param houses      with the share of their forecasts that came true
 * @param explanation what the provider says this share counts, in its own words; empty when it says nothing about it
 */
public record HouseComparison(List<HouseRecord> houses, String explanation) {
    public static final HouseComparison NONE = new HouseComparison(List.of(), "");

    public HouseComparison {
        houses = houses == null ? List.of() : List.copyOf(houses);
        explanation = explanation == null ? "" : explanation.strip();
    }
}
