package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketIndex;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

/**
 * Invented indexes: one over the twelve {@link DemoCompanies} of Demo Xetra, one over the sixty
 * {@link DemoUsCompanies}, and one per sector of each. The market overview, index watchlists, the
 * screener and the sector views so have two complete markets, a small one and one of a sensible size. They are at home in
 * Germany and the USA like their companies on the globe, so that the globe and the overview can go by each other.
 */
public final class DemoIndexes implements IndexCatalogPort, IndexMembersPort {
    static final String SOURCE = "Demo-Daten";
    public static final String ALL_ISIN = DemoCompanies.isin("DEMOIX0");
    public static final String US_ISIN = DemoCompanies.isin("DEMOUX0");
    public static final String US_NAME = "Demo-US-Index";

    /** The index over the companies of Demo Xetra as a chartable instrument; its level follows from the members' prices. */
    public static final Instrument INSTRUMENT = new Instrument("DEMO-IX", "Demo-Index 12", "Demo Xetra", "PKT", ALL_ISIN, "DEMOIX",
            BigDecimal.ONE, List.of("XETRA"), "DIX", "Index");
    public static final Instrument US_INSTRUMENT = new Instrument("DEMO-USIX", US_NAME, "Demo NYSE", "PKT", US_ISIN, "DEMOUX",
            BigDecimal.ONE, List.of(DemoUsCompanies.NYSE), "DUX", "Index");

    /**
     * An index whose level is the sum of its members' prices times their share counts over a divisor.
     *
     * @param companies the members
     * @param divisor   chosen so that the index stands at a round level at the members' given prices
     */
    public record Basket(Instrument instrument, String region, String regionLabel, String sectorPrefix, String sectorIsinBody,
                         List<DemoCompanies.Company> companies, BigDecimal divisor) {
        public Basket {
            companies = List.copyOf(companies);
        }

        /**
         * Index points per unit of a member's price: its share count over the divisor. The weight of a
         * member at any instant is this factor times its price over the index level.
         */
        public BigDecimal pointsPerPrice(DemoCompanies.Company company) {
            return BigDecimal.valueOf(company.shares()).divide(divisor, 8, RoundingMode.HALF_EVEN);
        }

        public Optional<BigDecimal> pointsPerPrice(String isin) {
            return companies.stream().filter(company -> company.isin().equals(isin)).findFirst().map(this::pointsPerPrice);
        }

        List<String> sectors() {
            Set<String> sectors = new LinkedHashSet<>();
            for (DemoCompanies.Company company : companies) sectors.add(company.sector());
            return List.copyOf(sectors);
        }

        private List<DemoCompanies.Company> inSector(String sector) {
            return companies.stream().filter(company -> company.sector().equals(sector)).toList();
        }

        private String sectorIsin(int position) {
            return DemoCompanies.isin(sectorIsinBody + (position + 1));
        }
    }

    /** Near 10,000 points at the members' starting prices. */
    private static final Basket XETRA = new Basket(INSTRUMENT, "DEMO", "Deutschland", "Demo ", "DEMOIX", DemoCompanies.all(), new BigDecimal("15.35"));
    /** Near 7,000 points at the members' given prices. */
    private static final Basket US = new Basket(US_INSTRUMENT, "DEMOUS", "USA", "Demo US ", "DEMOUX", DemoUsCompanies.all(), new BigDecimal("2150"));

    /** The two indexes over whole markets. */
    public static List<Basket> baskets() {
        return List.of(XETRA, US);
    }

    /** The two markets and one index per sector of each, near 1,000 points at the members' given prices. */
    private static final List<Basket> PRICED = Stream.concat(baskets().stream(), baskets().stream().flatMap(market -> {
        List<String> sectors = market.sectors();
        return IntStream.range(0, sectors.size()).mapToObj(position -> sector(market, sectors.get(position), position));
    })).toList();

    private static Basket sector(Basket market, String sector, int position) {
        Instrument whole = market.instrument();
        List<DemoCompanies.Company> members = market.inSector(sector);
        BigDecimal worth = members.stream().map(company -> new BigDecimal(company.open() == null ? "100" : company.open()).multiply(BigDecimal.valueOf(company.shares()))).reduce(BigDecimal.ZERO, BigDecimal::add);
        Instrument instrument = new Instrument(whole.id() + "-" + (position + 1), market.sectorPrefix() + sector, whole.venue(), "PKT",
                market.sectorIsin(position), "", BigDecimal.ONE, whole.exchangeIds(), "", "Index");
        return new Basket(instrument, market.region(), market.regionLabel(), "", "", members, worth.divide(new BigDecimal(1000), 4, RoundingMode.HALF_EVEN));
    }

    /** Every index with a level of its own: the two markets and their sectors. */
    static List<Basket> priced() {
        return PRICED;
    }

    public static Optional<Basket> basket(String isin) {
        return baskets().stream().filter(basket -> basket.instrument().isin().equals(isin)).findFirst();
    }

    static Optional<Basket> basketOfInstrument(String instrumentId) {
        return priced().stream().filter(basket -> basket.instrument().id().equals(instrumentId)).findFirst();
    }

    private final Clock clock;

    public DemoIndexes(Clock clock) {
        this.clock = clock;
    }

    @Override public IndexCatalog collectCatalog(Progress progress) {
        List<MarketIndex> indexes = new ArrayList<>();
        for (Basket basket : baskets()) {
            MarketIndex.IndexFilter region = new MarketIndex.IndexFilter("region", basket.region(), basket.regionLabel());
            indexes.add(new MarketIndex(basket.instrument().isin(), basket.instrument().name(), "demo://index/" + basket.instrument().id(),
                    basket.regionLabel(), basket.companies().size(), null, List.of(region)));
            List<String> sectors = basket.sectors();
            for (int i = 0; i < sectors.size(); i++) {
                String sector = sectors.get(i);
                indexes.add(new MarketIndex(basket.sectorIsin(i), basket.sectorPrefix() + sector,
                        "demo://index/" + basket.instrument().id() + "/" + sector.toLowerCase(Locale.ROOT).replace(' ', '-'), basket.regionLabel(),
                        basket.inSector(sector).size(), null, List.of(region, new MarketIndex.IndexFilter("sector", sector, sector))));
            }
        }
        (progress == null ? Progress.NONE : progress).report(1, 1, "Demo-Indizes", indexes.size());
        return new IndexCatalog(clock.instant(), SOURCE, "demo://index", indexes);
    }

    @Override public IndexComposition collectMembers(MarketIndex index) {
        List<IndexMember> members = members(index.isin());
        if (members.isEmpty()) {
            return new IndexComposition(index.isin(), index.name(), clock.instant(), IndexComposition.Status.UNAVAILABLE, null, List.of(),
                    SOURCE, "Die Demo-Daten kennen diesen Index nicht.");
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

    private static List<IndexMember> members(String isin) {
        for (Basket basket : baskets()) {
            if (basket.instrument().isin().equals(isin)) return members(basket.companies());
            List<String> sectors = basket.sectors();
            for (int i = 0; i < sectors.size(); i++) if (basket.sectorIsin(i).equals(isin)) return members(basket.inSector(sectors.get(i)));
        }
        return List.of();
    }

    private static List<IndexMember> members(List<DemoCompanies.Company> companies) {
        return companies.stream().map(company -> new IndexMember(company.isin(), company.instrument().name(), null, null,
                "demo://unternehmen/" + company.instrument().id())).toList();
    }
}
