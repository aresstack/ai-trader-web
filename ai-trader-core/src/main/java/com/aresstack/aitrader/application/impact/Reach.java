package com.aresstack.aitrader.application.impact;

import java.util.Arrays;
import java.util.List;
import java.util.Set;

/**
 * Which companies of an industry a rule means.
 *
 * @param kind      how they are chosen
 * @param homes     the countries for {@link Kind#FROM}
 * @param onlyWhen  the rule holds only for an event that concerns one of these countries; empty for every event
 */
record Reach(Kind kind, Set<String> homes, Set<String> onlyWhen) {
    enum Kind {
        /** Every company of the industry. */
        ALL,
        /** At home in a country that acts. */
        HOME,
        /** At home anywhere else. */
        ABROAD,
        /** At home in the country the dispute is with. */
        PARTNER,
        /** Selling a known share of its business there. */
        SALES,
        /** Buying a known share of its supplies there. */
        SUPPLY,
        /** Named in the reports of the event. */
        NAMED,
        /** At home in one of the given countries. */
        FROM
    }

    /** Europe in the tables: every country of the continent that has a listed company in the list. */
    private static final Set<String> EUROPE = Set.of("DE", "FR", "IT", "ES", "NL", "BE", "AT", "IE", "PT", "GR", "FI", "LU",
            "GB", "CH", "SE", "NO", "DK", "PL", "CZ", "HU", "RO", "SK", "IS");

    static Reach parse(String text) {
        String[] parts = text.split("@", 2);
        Set<String> only = parts.length > 1 ? Set.copyOf(List.of(parts[1].split(","))) : Set.of();
        String who = parts[0];
        if (who.startsWith("aus:")) return new Reach(Kind.FROM, Set.copyOf(Arrays.asList(who.substring(4).split(","))), only);
        return new Reach(switch (who) {
            case "alle" -> Kind.ALL;
            case "inland" -> Kind.HOME;
            case "ausland" -> Kind.ABROAD;
            case "partner" -> Kind.PARTNER;
            case "umsatz" -> Kind.SALES;
            case "einkauf" -> Kind.SUPPLY;
            case "genannt" -> Kind.NAMED;
            default -> throw new IllegalArgumentException("Unbekannte Reichweite: " + text);
        }, Set.of(), only);
    }

    /** True when a home country is meant by a code of the tables, where EU stands for all of Europe. */
    boolean from(String home) {
        return homes.contains(home) || homes.contains("EU") && EUROPE.contains(home);
    }
}
