package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What a share is looked at next to: the index that stands for its market, and similar companies. Both
 * follow from the collected index members and the {@link CompanyDirectory}; nothing is guessed from names.
 *
 * @param industry the company's industry; empty when unknown
 * @param market   the index of its market; null when none is known
 * @param peers    similar companies, the closest first
 */
public record Surroundings(String industry, Benchmark market, List<Peer> peers) {
    /** As many as fit one card and one request each stays bearable. */
    public static final int PEERS = 8;
    private static final int PEERS_MINIMUM = 3;

    /** An index a share is compared with. */
    public record Benchmark(String isin, String name) {
    }

    public record Peer(String isin, String name) {
    }

    /** An index that stands for a market, the most telling first: a member of several is compared with the first of them. */
    private enum Main {
        SP500("US6488151084", "S&P 500"), DOW("US2605661048", "Dow Jones"), NASDAQ100("US6311011026", "Nasdaq 100"), NASDAQ("XC0009694271", "Nasdaq"),
        DAX("DE0008469008", "DAX"), MDAX("DE0008467416", "MDAX"), SDAX("DE0009653386", "SDAX"), TECDAX("DE0007203275", "TecDAX"),
        CAC("FR0003500008", "CAC 40"), AEX("NL0000000107", "AEX"), ATX("AT0000999982", "ATX"), SMI("CH0009980894", "SMI"), IBEX("ES0SI0000005", "IBEX 35"),
        ITALY("DE000SLA2QL2", "Italien 40"), UK("DE000SLA1748", "UK 100"), BEL("BE0389555039", "BEL 20"), ESTOXX("EU0009658145", "Euro Stoxx 50"),
        ESTOXX_BROAD("EU0009658186", "Euro Stoxx"), EUROPE("EU0009658160", "Stoxx Europa 50"), NIKKEI("JP9010C00002", "Nikkei 225");

        private final String isin;
        private final String label;

        Main(String isin, String label) {
            this.isin = isin;
            this.label = label;
        }
    }

    public Surroundings {
        industry = industry == null ? "" : industry;
        peers = peers == null ? List.of() : List.copyOf(peers);
    }

    /**
     * @param leads lead index per country, for companies in none of the main indexes
     */
    public static Surroundings of(String isin, MarketMap map, CompanyDirectory directory, Collection<LeadIndex> leads) {
        String key = isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
        Map<String, MarketMap.Company> companies = new HashMap<>();
        for (MarketMap.Company company : map.companies()) companies.put(company.isin(), company);
        MarketMap.Company own = companies.get(key);
        String industry = directory.industryOf(key);
        return new Surroundings(industry, market(key, own, leads), peers(key, own, industry, companies, directory));
    }

    private static Benchmark market(String isin, MarketMap.Company own, Collection<LeadIndex> leads) {
        if (own != null) {
            Set<String> memberships = new HashSet<>();
            own.indexes().forEach(entry -> memberships.add(entry.index().isin().toUpperCase(Locale.ROOT)));
            for (Main main : Main.values()) if (memberships.contains(main.isin)) return new Benchmark(main.isin, main.label);
        }
        if (isin.length() >= 2) {
            for (LeadIndex lead : leads) if (lead.countryCode().equalsIgnoreCase(isin.substring(0, 2))) return new Benchmark(lead.isin(), lead.name());
        }
        // An invented or little known market: the broadest index that is about no single industry.
        return own == null ? null : own.indexes().stream().filter(entry -> entry.sectors().isEmpty())
                .max(Comparator.comparingInt(entry -> entry.members().map(members -> members.members().size()).orElse(0)))
                .map(entry -> new Benchmark(entry.index().isin(), entry.index().name())).orElse(null);
    }

    /**
     * Companies of the same industry; without one, members of the smallest industry index both share. Those
     * from the same country come first, among them those in the most indexes the company is in itself: they
     * are of its size.
     */
    private static List<Peer> peers(String isin, MarketMap.Company own, String industry, Map<String, MarketMap.Company> companies,
                                    CompanyDirectory directory) {
        List<MarketMap.Company> candidates = new ArrayList<>();
        for (String member : directory.members(industry)) {
            MarketMap.Company company = companies.get(member);
            if (company != null && !member.equals(isin)) candidates.add(company);
        }
        if (candidates.size() < PEERS_MINIMUM && own != null) {
            own.indexes().stream().filter(entry -> !entry.sectors().isEmpty() && entry.members().isPresent())
                    .min(Comparator.comparingInt(entry -> entry.members().get().members().size()))
                    .ifPresent(entry -> entry.members().get().members().forEach(member -> {
                        MarketMap.Company company = companies.get(member.isin().toUpperCase(Locale.ROOT));
                        if (company != null && !company.isin().equals(isin) && !candidates.contains(company)) candidates.add(company);
                    }));
        }
        Set<String> memberships = new HashSet<>();
        if (own != null) own.indexes().forEach(entry -> memberships.add(entry.index().isin()));
        String country = isin.length() < 2 ? "" : isin.substring(0, 2);
        String ownName = own == null ? "" : firstWord(own.name());
        Map<MarketMap.Company, Double> closeness = new HashMap<>();
        for (MarketMap.Company company : candidates) {
            long shared = company.indexes().stream().filter(entry -> memberships.contains(entry.index().isin())).count();
            double alike = memberships.isEmpty() ? company.indexes().size() * 0.05
                    : (double) shared / Math.max(1, memberships.size() + company.indexes().size() - shared);
            closeness.put(company, alike + (company.isin().startsWith(country) ? 1 : 0));
        }
        List<Peer> peers = new ArrayList<>();
        Set<String> names = new HashSet<>();
        candidates.stream().sorted(Comparator.comparing((MarketMap.Company company) -> closeness.get(company)).reversed()
                .thenComparing(MarketMap.Company::name)).forEach(company -> {
            // The other share class of the company itself, or of one already listed, is no neighbour.
            String name = firstWord(company.name());
            if (peers.size() < PEERS && !name.equals(ownName) && names.add(name)) peers.add(new Peer(company.isin(), company.name()));
        });
        return peers;
    }

    private static String firstWord(String name) {
        String[] words = name.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd} ]", " ").strip().split("\\s+");
        // "Deutsche Bank" and "Deutsche Telekom", "First Financial" and "First Interstate" are different companies.
        return words.length > 1 ? words[0] + " " + words[1] : words[0];
    }

    /** What the industry's comparison stands on, e.g. "Halbleiter". */
    public Optional<String> industryName() {
        return industry.isBlank() ? Optional.empty() : Optional.of(industry);
    }
}
