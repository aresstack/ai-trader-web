package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.domain.world.CaseDirection;
import com.aresstack.aitrader.domain.world.Certainty;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The maintained table of what an event does to an industry, and why. It is a text file with a source per line, so it
 * can be read, checked and extended without touching code. Whatever has no source is marked as a guess.
 */
public final class ImpactRules {
    /**
     * @param set      the rule set an event names
     * @param target   industry code, ISIN of one company or {@code *} for every industry
     * @param effect   for the event's first direction; the opposite direction turns it round
     * @param towards  reason for the first direction
     * @param back     reason for the opposite direction
     */
    record Rule(String set, String target, Reach reach, Effect effect, Certainty certainty, String towards, String back, List<Source> sources) {
        Effect effect(CaseDirection direction) {
            return direction == CaseDirection.BACK ? effect.opposite() : effect;
        }

        String reason(CaseDirection direction) {
            return direction == CaseDirection.BACK ? back : towards;
        }

        boolean everyIndustry() {
            return target.equals("*");
        }
    }

    /** Why an event concerns a country its reports need not name. */
    record CountryRule(String set, String country, Certainty certainty, String reason, List<Source> sources) {
    }

    /**
     * A documented share of a company's business in a country.
     *
     * @param percent share in percent; null when the link is known but not its size
     * @param what    what the share is of, "Umsatz" or "Autos"; {@link #SUPPLY} for what it buys there, with the goods behind a
     *                colon where the figure covers only them: "Einkauf: Schuhe"
     * @param period  "Geschäftsjahr 2025"
     */
    public record Exposure(String isin, String country, Double percent, String what, String period, Source source) {
        public static final String SALES = "Umsatz", SUPPLY = "Einkauf";

        /** True for goods bought there, false for business done there. */
        public boolean supply() {
            return what.startsWith(SUPPLY);
        }

        /** What the percentage is of, in the genitive: "des Umsatzes", "der Autos", "des Einkaufs", "der Schuhe". */
        public String whole() {
            if (what.equals(SALES)) return "des Umsatzes";
            if (what.equals(SUPPLY)) return "des Einkaufs";
            return "der " + what.substring(what.indexOf(':') + 1).strip();
        }
    }

    private final Map<String, Source> sources = new LinkedHashMap<>();
    private final Map<String, List<Rule>> rules = new LinkedHashMap<>();
    private final Map<String, List<CountryRule>> countries = new LinkedHashMap<>();
    private final Map<String, List<Exposure>> exposures = new LinkedHashMap<>();

    public static ImpactRules bundled() {
        return new ImpactRules(TableFile.rows("sources.tsv", 4), TableFile.rows("rules.tsv", 8),
                TableFile.rows("country-rules.tsv", 5), TableFile.rows("exposures.tsv", 6));
    }

    ImpactRules(List<String[]> sourceRows, List<String[]> ruleRows, List<String[]> countryRows, List<String[]> exposureRows) {
        for (String[] row : sourceRows) sources.put(row[0], new Source(row[0], row[1], row[2], row[3]));
        for (String[] row : ruleRows) {
            rules.computeIfAbsent(row[0], set -> new ArrayList<>()).add(new Rule(row[0], row[1], Reach.parse(row[2]), Effect.of(row[3]),
                    certainty(row[4]), row[5], row[6], sources(row[7])));
        }
        for (String[] row : countryRows) {
            countries.computeIfAbsent(row[0], set -> new ArrayList<>()).add(new CountryRule(row[0], row[1], certainty(row[2]), row[3], sources(row[4])));
        }
        for (String[] row : exposureRows) {
            exposures.computeIfAbsent(row[0], isin -> new ArrayList<>()).add(new Exposure(row[0], row[1], Double.valueOf(row[2]), row[3], row[4],
                    source(row[5])));
        }
    }

    private static Certainty certainty(String word) {
        return Arrays.stream(Certainty.values()).filter(value -> value.label().equalsIgnoreCase(word)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unbekannte Sicherheit: " + word));
    }

    private Source source(String id) {
        return Optional.ofNullable(sources.get(id)).orElseThrow(() -> new IllegalArgumentException("Quelle fehlt: " + id));
    }

    private List<Source> sources(String ids) {
        return ids.isBlank() ? List.of() : Arrays.stream(ids.split("\\s+")).map(this::source).toList();
    }

    /** The rules of one or several sets, separated by blanks as an event names them. */
    List<Rule> rules(String sets) {
        List<Rule> found = new ArrayList<>();
        for (String set : sets.split("\\s+")) found.addAll(rules.getOrDefault(set, List.of()));
        return found;
    }

    List<CountryRule> countries(String sets) {
        List<CountryRule> found = new ArrayList<>();
        for (String set : sets.split("\\s+")) found.addAll(countries.getOrDefault(set, List.of()));
        return found;
    }

    /** The documented shares of a company; empty when none is known. */
    public List<Exposure> exposures(String isin) {
        return exposures.getOrDefault(isin, List.of());
    }

    Collection<String> sets() {
        return rules.keySet();
    }

    Collection<Source> sources() {
        return sources.values();
    }
}
