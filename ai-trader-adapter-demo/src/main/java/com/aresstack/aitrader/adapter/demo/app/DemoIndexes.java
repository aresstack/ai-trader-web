package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.application.indexes.BranchGuide;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketIndex;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Invented indexes: one over the twelve {@link DemoCompanies} of Demo Xetra, one over the sixty
 * {@link DemoUsCompanies}, and of each some for single lines of business. The market overview, index watchlists, the
 * screener and the sector views so have two complete markets, a small one and one of a sensible size. They are at home in
 * Germany and the USA like their companies on the globe, so that the globe and the overview can go by each other.
 *
 * <p>As with the real ones not every line of business has an index: chips, for example, are only measured by their companies.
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
     * An index of a market for one line of business.
     *
     * @param number   the end of its ISIN, never used for another one; the market itself has the zero
     * @param name     what it is called behind the name of its market
     * @param business the line of business, as in the {@link BranchGuide}
     */
    record Line(int number, String name, String business) {
    }

    /**
     * An index whose level is the sum of its members' prices times their share counts over a divisor.
     *
     * @param lines     the lines of business of a whole market that have an index of their own
     * @param companies the members
     * @param divisor   chosen so that the index stands at a round level at the members' given prices
     */
    public record Basket(Instrument instrument, String region, String regionLabel, List<Line> lines, List<DemoCompanies.Company> companies, BigDecimal divisor) {
        public Basket {
            lines = List.copyOf(lines);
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

        private List<DemoCompanies.Company> in(Line line) {
            return companies.stream().filter(company -> BranchGuide.bundled().of(BUSINESSES.get(company.isin())).contains(line.business())).toList();
        }

        private String isin(Line line) {
            return DemoCompanies.isin(instrument.wkn() + line.number());
        }
    }

    /** The industry of every invented company by its ISIN. */
    private static final Map<String, Classified> BUSINESSES = DemoStockFigures.sectors().stream().collect(Collectors.toUnmodifiableMap(Classified::isin, Function.identity()));

    /** Near 10,000 points at the members' starting prices. */
    private static final Basket XETRA = new Basket(INSTRUMENT, "DEMO", "Deutschland", List.of(new Line(1, "Demo Industrie", "Industrie"), new Line(2, "Demo Technologie", "Technologie"),
            new Line(4, "Demo Versorger", "Strom und Wasser"), new Line(6, "Demo Gesundheit", "Pharma und Gesundheit")), DemoCompanies.all(), new BigDecimal("15.35"));
    /** Near 7,000 points at the members' given prices. */
    private static final Basket US = new Basket(US_INSTRUMENT, "DEMOUS", "USA", List.of(new Line(1, "Demo US Technologie", "Technologie"), new Line(5, "Demo US Gesundheit", "Pharma und Gesundheit"),
            new Line(7, "Demo US Industrie", "Industrie"), new Line(8, "Demo US Öl und Gas", "Öl und Gas"), new Line(10, "Demo US Versorger", "Strom und Wasser"),
            new Line(11, "Demo US Immobilien", "Immobilien"), new Line(12, "Demo US Banken", "Banken"), new Line(13, "Demo US Handel", "Handel"),
            new Line(14, "Demo US Lebensmittel", "Lebensmittel und Getränke")), DemoUsCompanies.all(), new BigDecimal("2150"));

    /** The two indexes over whole markets. */
    public static List<Basket> baskets() {
        return List.of(XETRA, US);
    }

    /** The two markets and their lines of business, those near 1,000 points at the members' given prices. At another level they would jump: the days of before are stored. */
    private static final List<Basket> PRICED = Stream.concat(baskets().stream(), baskets().stream().flatMap(market -> market.lines().stream().map(line -> index(market, line)))).toList();

    private static Basket index(Basket market, Line line) {
        Instrument whole = market.instrument();
        List<DemoCompanies.Company> members = market.in(line);
        BigDecimal worth = members.stream().map(company -> new BigDecimal(company.open() == null ? "100" : company.open()).multiply(BigDecimal.valueOf(company.shares()))).reduce(BigDecimal.ZERO, BigDecimal::add);
        Instrument instrument = new Instrument(whole.id() + "-" + line.number(), line.name(), whole.venue(), "PKT", market.isin(line), "", BigDecimal.ONE,
                whole.exchangeIds(), "", "Index");
        return new Basket(instrument, market.region(), market.regionLabel(), List.of(), members, worth.divide(new BigDecimal(1000), 4, RoundingMode.HALF_EVEN));
    }

    /** Every index with a level of its own: the two markets and their lines of business. */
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
            for (Line line : basket.lines()) {
                indexes.add(new MarketIndex(basket.isin(line), line.name(), "demo://index/" + basket.instrument().id() + "/" + line.business().toLowerCase(Locale.ROOT).replace(' ', '-'),
                        basket.regionLabel(), basket.in(line).size(), null, List.of(region, new MarketIndex.IndexFilter("sector", line.business(), line.business()))));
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
        return priced().stream().filter(index -> index.instrument().isin().equals(isin)).findFirst().map(index -> members(index.companies())).orElse(List.of());
    }

    private static List<IndexMember> members(List<DemoCompanies.Company> companies) {
        return companies.stream().map(company -> new IndexMember(company.isin(), company.instrument().name(), null, null,
                "demo://unternehmen/" + company.instrument().id())).toList();
    }
}
