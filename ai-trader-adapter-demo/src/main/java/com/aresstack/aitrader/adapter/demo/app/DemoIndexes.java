package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Invented indexes over the {@link DemoCompanies}: one with all of them and one per sector, so
 * the market overview, index watchlists and the sector views have a small, complete universe.
 */
public final class DemoIndexes implements IndexCatalogPort, IndexMembersPort {
    static final String SOURCE = "Demo-Daten";
    public static final String ALL_ISIN = DemoCompanies.isin("DEMOIX0");
    private static final MarketIndex.IndexFilter REGION = new MarketIndex.IndexFilter("region", "DEMO", "Demoland");

    /** The index over all companies as a chartable instrument; its level follows from the members' prices. */
    public static final com.aresstack.aitrader.domain.Instrument INSTRUMENT = new com.aresstack.aitrader.domain.Instrument(
            "DEMO-IX", "Demo-Index 12", "Demo Xetra", "PKT", ALL_ISIN, "DEMOIX", java.math.BigDecimal.ONE, List.of("XETRA"), "DIX", "Index");
    /** Chosen so that the index stands near 10,000 points at the members' starting prices. */
    private static final java.math.BigDecimal DIVISOR = new java.math.BigDecimal("15.35");

    /**
     * Index points per unit of a member's price: its share count over the divisor. The weight of a
     * member at any instant is this factor times its price over the index level.
     */
    public static java.math.BigDecimal pointsPerPrice(DemoCompanies.Company company) {
        return java.math.BigDecimal.valueOf(company.shares()).divide(DIVISOR, 8, java.math.RoundingMode.HALF_EVEN);
    }

    public static java.util.Optional<java.math.BigDecimal> pointsPerPrice(String isin) {
        return DemoCompanies.byIsin(isin).map(DemoIndexes::pointsPerPrice);
    }

    private final Clock clock;

    public DemoIndexes(Clock clock) {
        this.clock = clock;
    }

    @Override public IndexCatalog collectCatalog(Progress progress) {
        List<MarketIndex> indexes = new ArrayList<>();
        indexes.add(new MarketIndex(ALL_ISIN, "Demo-Index 12", "demo://index/alle", "Demoland", DemoCompanies.all().size(), null,
                List.of(REGION)));
        List<String> sectors = sectors();
        for (int i = 0; i < sectors.size(); i++) {
            String sector = sectors.get(i);
            indexes.add(new MarketIndex(sectorIsin(i), "Demo " + sector, "demo://index/" + sector.toLowerCase(), "Demoland",
                    members(sector).size(), null, List.of(REGION, new MarketIndex.IndexFilter("sector", sector, sector))));
        }
        (progress == null ? Progress.NONE : progress).report(1, 1, "Demo-Indizes", indexes.size());
        return new IndexCatalog(clock.instant(), SOURCE, "demo://index", indexes);
    }

    @Override public IndexComposition collectMembers(MarketIndex index) {
        List<IndexMember> members;
        if (index.isin().equals(ALL_ISIN)) {
            members = members(null);
        } else {
            List<String> sectors = sectors();
            int position = -1;
            for (int i = 0; i < sectors.size(); i++) if (sectorIsin(i).equals(index.isin())) position = i;
            if (position < 0) {
                return new IndexComposition(index.isin(), index.name(), clock.instant(), IndexComposition.Status.UNAVAILABLE, null, List.of(),
                        SOURCE, "Die Demo-Daten kennen diesen Index nicht.");
            }
            members = members(sectors.get(position));
        }
        return new IndexComposition(index.isin(), index.name(), clock.instant(), IndexComposition.Status.COMPLETE, members.size(), members,
                SOURCE, null);
    }

    @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
        if (!from.complete() || !to.complete()) throw new IllegalArgumentException("Nur vollständige Zusammensetzungen sind vergleichbar.");
        List<IndexMember> added = to.members().stream().filter(member -> from.member(member.isin()).isEmpty()).toList();
        List<IndexMember> removed = from.members().stream().filter(member -> to.member(member.isin()).isEmpty()).toList();
        return new IndexComposition.Change(from.indexIsin(), from.collectedAt(), to.collectedAt(), added, removed,
                to.members().size() - added.size());
    }

    private static String sectorIsin(int position) {
        return DemoCompanies.isin("DEMOIX" + (position + 1));
    }

    private static List<String> sectors() {
        Set<String> sectors = new LinkedHashSet<>();
        for (DemoCompanies.Company company : DemoCompanies.all()) sectors.add(company.sector());
        return List.copyOf(sectors);
    }

    private static List<IndexMember> members(String sector) {
        return DemoCompanies.all().stream().filter(company -> sector == null || company.sector().equals(sector))
                .map(company -> new IndexMember(company.isin(), company.instrument().name(), null, null,
                        "demo://unternehmen/" + company.instrument().id())).toList();
    }
}
