package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.research.history.HistoryGroup;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * The indexes a locally computed screener can search: the collected index members the
 * application already has, addressed by the index part of a filter code such as
 * {@code idx_sp500}.
 */
public final class IndexUniverses {
    /**
     * @param code   index part of the filter code, e.g. {@code sp500}
     * @param index  exact name of the collected index whose members form the universe
     * @param market where the members are at home
     */
    public record Definition(String code, String label, String index, HomeMarket market) { }

    /**
     * @param expected member count the index provider states; null when unknown
     */
    public record Universe(Definition definition, List<IndexMember> members, Integer expected) {
        public Universe {
            members = List.copyOf(members);
        }

        /** False when the collected list is known to miss members. */
        public boolean complete() {
            return expected == null || members.size() >= expected;
        }
    }

    /** Codes of the demo mode's two indexes: twelve invented shares at Demo Xetra, sixty at a demo New York. */
    public static final String DEMO = "demo", DEMO_US = "demo-us";

    private static final HomeMarket EURO = new HomeMarket("eur", "Euro-Handelsplätze", "EUR", HomeMarket.GERMANY.exchangeIds(),
            HomeMarket.GERMANY.venueWords(), HomeMarket.GERMANY.zone());

    /** The codes of the screener provider for the American indexes, and own ones for the others. */
    public static List<Definition> defaults() {
        return List.of(
                new Definition("sp500", "S&P 500", "S&P 500 INDEX,RTH", HomeMarket.US),
                new Definition("ndx", "Nasdaq 100", "NASDAQ-100 (DRM)", HomeMarket.US),
                new Definition("dji", "Dow Jones", "Dow Jones Industrial Average Index", HomeMarket.US),
                new Definition("sp100", "S&P 100", "S&P 100 INDEX,RTH", HomeMarket.US),
                new Definition("dax", "DAX", "DAX Performance-Index", HomeMarket.GERMANY),
                new Definition("mdax", "MDAX", "MDAX Performance-Index", HomeMarket.GERMANY),
                new Definition("sdax", "SDAX", "SDAX Performance-Index", HomeMarket.GERMANY),
                new Definition("tecdax", "TecDAX", "TecDAX", HomeMarket.GERMANY),
                new Definition("estoxx50", "EURO STOXX 50", "EURO STOXX 50 Index (Kurs) (EUR)", EURO),
                // The invented indexes of the application's demo mode; they are only ever collected there.
                new Definition(DEMO_US, "Demo-US-Index", "Demo-US-Index", HomeMarket.US),
                new Definition(DEMO, "Demo-Index 12", "Demo-Index 12", HomeMarket.GERMANY));
    }

    private final Supplier<IndexCatalog> catalog;
    private final Function<String, Optional<IndexComposition>> compositions;
    private final List<Definition> definitions;

    /**
     * @param compositions the newest collected composition by index ISIN
     */
    public IndexUniverses(Supplier<IndexCatalog> catalog, Function<String, Optional<IndexComposition>> compositions) {
        this(catalog, compositions, defaults());
    }

    public IndexUniverses(Supplier<IndexCatalog> catalog, Function<String, Optional<IndexComposition>> compositions,
                          List<Definition> definitions) {
        this.catalog = catalog;
        this.compositions = compositions;
        this.definitions = List.copyOf(definitions);
    }

    public List<Definition> definitions() {
        return definitions;
    }

    public Optional<Definition> definition(String code) {
        String wanted = code == null ? "" : code.toLowerCase(Locale.ROOT);
        return definitions.stream().filter(definition -> definition.code().equals(wanted)).findFirst();
    }

    /** The collected members of the index; empty when the code is unknown or nothing is collected yet. */
    public Optional<Universe> find(String code) {
        Optional<Definition> definition = definition(code);
        if (definition.isEmpty()) return Optional.empty();
        IndexCatalog current = catalog.get();
        if (current == null) return Optional.empty();
        Optional<MarketIndex> index = current.indexes().stream()
                .filter(candidate -> candidate.name().equalsIgnoreCase(definition.get().index())).findFirst();
        Optional<IndexComposition> composition = index.flatMap(value -> compositions.apply(value.isin()));
        if (composition.isEmpty() || composition.get().members().isEmpty()) return Optional.empty();
        Integer expected = composition.get().expectedCount() != null ? composition.get().expectedCount()
                : index.get().constituentCount();
        return Optional.of(new Universe(definition.get(), composition.get().members(), expected));
    }

    /** The members of the index as the collector of daily bars reads them; empty like {@link #find}. */
    public Optional<HistoryGroup> group(String code) {
        return find(code).map(universe -> new HistoryGroup(universe.definition().code(), universe.definition().label(),
                universe.members().stream().filter(member -> member.isin() != null && !member.isin().isBlank())
                        .map(member -> new HistoryGroup.Member(member.isin(), member.name(), universe.definition().market())).toList()));
    }
}
