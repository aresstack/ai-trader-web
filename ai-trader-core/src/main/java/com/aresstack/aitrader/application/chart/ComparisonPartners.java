package com.aresstack.aitrader.application.chart;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.briefing.Surroundings;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * What a share is naturally compared with: the index of its market and the index of its industry. Both
 * follow from the collected index members, never from a name.
 *
 * @param market  the index of its market; null when none is known
 * @param sectors industry indexes the share is a member of, the closest first: those of its own country,
 *                among them the narrowest. Not every index has prices at the broker, so there are several
 */
public record ComparisonPartners(Partner market, List<Partner> sectors) {
    /** An index of three shares says more about these three than about an industry. */
    private static final int MEMBERS_MINIMUM = 4;
    private static final int SECTORS = 6;

    /**
     * @param isin  the index
     * @param name  its short name as people say it, for an industry index the industry
     * @param index its full name
     */
    public record Partner(String isin, String name, String index) {
    }

    public ComparisonPartners {
        sectors = sectors == null ? List.of() : List.copyOf(sectors);
    }

    /** @param leads lead index per country, for shares in none of the main indexes */
    public static ComparisonPartners of(String isin, MarketMap map, CompanyDirectory directory, Collection<LeadIndex> leads) {
        String key = isin == null ? "" : isin.strip().toUpperCase(Locale.ROOT);
        Surroundings.Benchmark benchmark = Surroundings.of(key, map, directory, leads).market();
        // The lead index of a country is nothing to compare that same index with.
        Partner market = benchmark == null || benchmark.isin().equalsIgnoreCase(key) ? null
                : new Partner(benchmark.isin(), benchmark.name(), benchmark.name());
        List<Partner> sectors = map.companies().stream().filter(company -> company.isin().equals(key)).findFirst().map(company -> company.indexes().stream()
                .filter(entry -> !entry.sectors().isEmpty() && members(entry) >= MEMBERS_MINIMUM)
                .sorted(Comparator.comparingInt((MarketMap.IndexEntry entry) -> distance(entry, company)).thenComparingInt(ComparisonPartners::members))
                .limit(SECTORS)
                .map(entry -> new Partner(entry.index().isin(), entry.sectors().getFirst(), entry.index().name())).toList()).orElse(List.of());
        return new ComparisonPartners(market, sectors);
    }

    /** 0 for an index of the company's own country, 1 for its region, 2 for everything else. */
    private static int distance(MarketMap.IndexEntry entry, MarketMap.Company company) {
        if (company.country() == null) return 2;
        if (entry.countries().contains(company.country().name())) return 0;
        return entry.regions().contains(company.country().region()) ? 1 : 2;
    }

    private static int members(MarketMap.IndexEntry entry) {
        return entry.members().map(members -> members.members().size()).orElse(0);
    }
}
