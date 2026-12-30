package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.world.WordFinder;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * The companies an event can reach: the members of the large American, German and European indexes with their
 * industries. A share outside the list is placed by its industry label with {@link #outside}.
 */
public final class Companies {
    private final Map<String, Company> byIsin = new LinkedHashMap<>();
    private final Map<String, List<Company>> byIndustry = new LinkedHashMap<>();
    private final WordFinder names = new WordFinder();
    private final List<String> named = new ArrayList<>();
    private final Industries industries;

    public static Companies bundled(Industries industries) {
        return new Companies(TableFile.rows("companies.tsv", 7), industries);
    }

    /** @param rows ISIN, name, industry codes, home country, market, size and the names used in headlines */
    public Companies(List<String[]> rows, Industries industries) {
        this.industries = industries;
        for (String[] row : rows) {
            Company company = new Company(row[0], row[1], Arrays.stream(row[2].split(",")).map(String::strip).toList(), row[3],
                    Company.Market.valueOf(row[4]), Integer.parseInt(row[5]));
            byIsin.put(company.isin(), company);
            for (String code : company.industries()) byIndustry.computeIfAbsent(code, key -> new ArrayList<>()).add(company);
            for (String name : row[6].split("\\|")) {
                if (name.isBlank()) continue;
                // A company's name is written with capitals; "apple" in a headline is a fruit.
                names.add("=" + name.strip());
                named.add(company.isin());
            }
        }
    }

    public Industries industries() {
        return industries;
    }

    public Optional<Company> find(String isin) {
        return Optional.ofNullable(isin == null ? null : byIsin.get(isin.toUpperCase(Locale.ROOT)));
    }

    public Collection<Company> all() {
        return byIsin.values();
    }

    /** The companies of an industry, also those that only do a part of their business there. */
    public List<Company> in(String industry) {
        return byIndustry.getOrDefault(industry, List.of());
    }

    /** The ISINs of the companies a headline names. */
    public Set<String> named(String headline) {
        Set<String> found = new LinkedHashSet<>();
        for (WordFinder.Hit hit : names.find(headline)) found.add(named.get(hit.term()));
        return found;
    }

    /**
     * The companies a word or name fits, the closest first and the best known first among equals: "Nvidia", "VW",
     * "Deutsche". An ISIN finds exactly its company.
     */
    public List<Company> search(String words) {
        String wanted = words == null ? "" : words.strip().toLowerCase(Locale.ROOT);
        if (wanted.isEmpty()) return List.of();
        Optional<Company> exact = find(wanted);
        if (exact.isPresent()) return List.of(exact.get());
        Set<String> called = named(words.strip());
        Map<Company, Integer> found = new LinkedHashMap<>();
        for (Company company : all()) {
            String name = company.name().toLowerCase(Locale.ROOT);
            int rank = name.equals(wanted) ? 0 : called.contains(company.isin()) ? 1 : name.startsWith(wanted) ? 2 : name.contains(wanted) ? 3 : 4;
            if (rank < 4) found.put(company, rank);
        }
        return found.entrySet().stream().sorted(Map.Entry.<Company, Integer>comparingByValue()
                .thenComparing(entry -> entry.getKey().size())).map(Map.Entry::getKey).toList();
    }

    /**
     * A share that is not in the list, placed by the industry label its source gives. Its country is read from the
     * ISIN, which names the country of registration.
     */
    public Company outside(String isin, String name, String industryLabel) {
        String home = isin != null && isin.length() > 2 ? isin.substring(0, 2).toUpperCase(Locale.ROOT) : "";
        Company.Market market = home.equals("US") ? Company.Market.US : home.equals("DE") ? Company.Market.DE : Company.Market.EU;
        List<String> codes = industries.named(industryLabel).map(industry -> List.of(industry.code())).orElse(List.of());
        return new Company(isin == null ? "" : isin, name == null || name.isBlank() ? isin : name, codes, home, market, 3);
    }
}
