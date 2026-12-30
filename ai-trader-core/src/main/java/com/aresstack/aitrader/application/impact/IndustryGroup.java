package com.aresstack.aitrader.application.impact;

import java.util.List;

/**
 * Industries people speak of as one: "Autos" are the makers, their suppliers and the dealers. One icon on the globe and
 * one bar in a country stands for each.
 *
 * @param industries names of the company directory
 * @param rest       companies of every kind end up here, so it is never what a country is known for
 */
public record IndustryGroup(String code, String label, List<String> industries, boolean rest) {
    /** For companies nobody put into an industry. */
    public static final IndustryGroup UNKNOWN = new IndustryGroup("", "Ohne Zuordnung", List.of(), true);

    public IndustryGroup {
        industries = List.copyOf(industries);
    }

    public boolean unknown() {
        return code.isEmpty();
    }
}
