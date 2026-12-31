package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Company;
import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.application.MarketMap.IndexEntry;
import com.aresstack.aitrader.application.research.screener.IndexUniverses;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketGeography.Country;
import com.aresstack.aitrader.domain.MarketScope;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The lines of business at one place: which indexes stand for each of them there and which companies it has.
 *
 * <p>A line is only ever measured at one {@link Home}. American and German car makers move on different days and in different
 * money, so what stands for "Autos" in the USA is not mixed with what does so in Germany; the indexes of other places are
 * listed beside it and never added to it.
 *
 * @param home    where all numbers come from
 * @param shelves the lines of business that have an index or a company there, in alphabetical order
 * @param priced  of how many companies the daily prices stand for the place
 * @param unknown how many of those are on no shelf, because nobody knows what they do
 */
public record BranchBoard(Home home, List<Shelf> shelves, int priced, int unknown) {
    /**
     * A place whose companies are measured together.
     *
     * @param name      as the user reads it: "USA"
     * @param countries the ISO codes of its countries
     * @param markets   the indexes whose companies' daily prices the application keeps anyway, by their code in
     *                  {@link IndexUniverses}; empty for a place it keeps none of unasked
     * @param wider     further indexes by their ISIN, whose companies are read when somebody looks at the place: of the fifty
     *                  biggest of Europe alone most lines of business would have two or three
     */
    public record Home(String name, Set<String> countries, List<String> markets, List<String> wider) {
        /** So many companies are read at most for a place whose prices nobody keeps before he looks at it. */
        private static final int MOST = 600;
        /** Three places have big indexes the application reads every day, the others only what comdirect lists. */
        private static final Home USA = new Home("USA", Set.of("US"), List.of("sp500", IndexUniverses.DEMO_US), List.of()),
                GERMANY = new Home("Deutschland", Set.of("DE"), List.of("dax", "mdax", "sdax", "tecdax", IndexUniverses.DEMO), List.of()),
                // "Stoxx Europe 50" with those from London and Zurich, and "Euro Stoxx" with about 260 of the euro area.
                EUROPE = new Home(MarketGeography.EUROPE, MarketGeography.codes(MarketGeography.EUROPE), List.of("estoxx50"), List.of("EU0009658160", "EU0009658186"));

        public Home {
            countries = Set.copyOf(countries);
            markets = List.copyOf(markets);
            wider = List.copyOf(wider);
        }

        private Home(String name, Set<String> countries) {
            this(name, countries, List.of(), List.of());
        }

        /**
         * The place a choice means. Without one it is the USA, which has by far the most companies. A single country of Europe
         * has no sector indexes of its own, so it is measured by Europe, and the name says so.
         */
        public static Home of(Filter filter, MarketMap map) {
            Optional<IndexEntry> index = filter.index().flatMap(place -> map.index(place.index()));
            if (index.isPresent()) {
                List<String> countries = index.get().countries(), regions = index.get().regions();
                return !countries.isEmpty() ? country(countries.getFirst()) : regions.isEmpty() ? USA : region(regions.getFirst());
            }
            if (filter.country() != null) return country(filter.country());
            if (filter.area().isPresent()) return area(filter.area().get());
            return filter.region() == null ? USA : region(filter.region());
        }

        private static Home country(String name) {
            if (name.equals(USA.name())) return USA;
            if (name.equals(GERMANY.name())) return GERMANY;
            Optional<Country> country = MarketGeography.countryNamed(name);
            if (country.filter(known -> known.region().equals(EUROPE.name())).isPresent()) return EUROPE;
            return new Home(name, country.map(known -> Set.of(known.code())).orElse(Set.of()));
        }

        private static Home region(String name) {
            if (name.equals(EUROPE.name())) return EUROPE;
            Set<String> codes = MarketGeography.codes(name);
            // "Welt" and "Rohstoffe" are no places.
            return codes.isEmpty() || codes.containsAll(USA.countries()) ? USA : new Home(name, codes);
        }

        /** Such as the euro area: Europe when most of its countries are there. */
        private static Home area(MarketScope.Place place) {
            if (place.countries().containsAll(USA.countries())) return USA;
            if (place.countries().stream().filter(EUROPE.countries()::contains).count() * 2 >= place.countries().size()) return EUROPE;
            return new Home(place.name(), place.countries());
        }

        /** Those of its markets whose companies the map knows, by their code; in the demo mode others than with a real broker. */
        public List<String> known(MarketMap map) {
            return IndexUniverses.defaults().stream().filter(market -> markets.contains(market.code()) && index(market, map).isPresent()).map(IndexUniverses.Definition::code).toList();
        }

        private static Optional<IndexEntry> index(IndexUniverses.Definition market, MarketMap map) {
            return map.indexes().stream().filter(entry -> entry.index().name().equalsIgnoreCase(market.index()) && size(entry) > 0).findFirst();
        }

        /**
         * The companies whose daily prices stand for the place, each with its name: those of its own indexes, and where the map
         * has none of them those of its best known ones, which are read when somebody looks at the place.
         */
        public Map<String, String> priced(MarketMap map) {
            List<IndexEntry> indexes = Stream.concat(IndexUniverses.defaults().stream().filter(market -> markets.contains(market.code())).flatMap(market -> index(market, map).stream()),
                    wider.stream().flatMap(isin -> map.index(isin).stream()).filter(entry -> size(entry) > 0)).toList();
            if (indexes.isEmpty()) indexes = map.indexes().stream().filter(entry -> entry.sectors().isEmpty() && inside(entry)).sorted(BEST_KNOWN).toList();
            Map<String, String> companies = new LinkedHashMap<>();
            for (IndexEntry index : indexes) {
                Map<String, String> more = new LinkedHashMap<>(companies);
                index.members().ifPresent(list -> list.members().stream().filter(member -> !member.isin().isBlank())
                        .forEach(member -> more.putIfAbsent(member.isin().toUpperCase(Locale.ROOT), member.name())));
                if (more.size() <= MOST) companies = more;
            }
            return companies;
        }

        private boolean seat(Company company) {
            return company.country() != null && countries.contains(company.country().code());
        }

        /** Whether an index is one of the place or of a part of it. */
        private boolean inside(IndexEntry entry) {
            return entry.countries().isEmpty() ? entry.regions().contains(name)
                    : entry.countries().stream().allMatch(country -> MarketGeography.countryNamed(country).filter(known -> countries.contains(known.code())).isPresent());
        }

        /** Whether an index stands for this very place: one of Germany alone does not stand for Europe. */
        private boolean stands(IndexEntry entry) {
            return entry.countries().isEmpty() ? countries.size() > 1 && entry.regions().contains(name) : countries.size() == 1 && entry.countries().contains(name);
        }
    }

    /**
     * A line of business at the home of the board.
     *
     * @param name      as in the {@link BranchGuide}
     * @param own       the indexes that stand for it there, the one with the most companies first
     * @param others    those that stand for it elsewhere, in the order of the {@link IndexGuide}
     * @param companies all of its companies that have their seat there or are in one of the big indexes of the place
     * @param kept      those of them whose daily prices stand for the place, by their ISIN
     */
    public record Shelf(String name, List<IndexEntry> own, List<IndexEntry> others, List<Company> companies, Set<String> kept) {
        public Shelf {
            own = List.copyOf(own);
            others = List.copyOf(others);
            companies = List.copyOf(companies);
            kept = Set.copyOf(kept);
        }

        /** All its indexes, those at home first. */
        public List<IndexEntry> indexes() {
            List<IndexEntry> all = new ArrayList<>(own);
            all.addAll(others);
            return all;
        }
    }

    /** The best known index first, as the {@link IndexGuide} has them. */
    private static final Comparator<IndexEntry> BEST_KNOWN = Comparator.comparingInt(entry -> IndexGuide.bundled().about(entry.index().isin())
            .map(about -> about.place() + (about.main() ? 0 : IndexGuide.bundled().size())).orElse(Integer.MAX_VALUE));

    public BranchBoard {
        shelves = List.copyOf(shelves);
    }

    /** @param filter only where it narrows the overview to a place counts here; text and line of business do not */
    public static BranchBoard of(MarketMap map, Filter filter) {
        Home home = Home.of(filter, map);
        // An index somebody has picked shows its place, and does not leave out the others.
        Filter place = new Filter(null, filter.region(), filter.country(), null, new MarketScope(filter.area().orElse(null), null));
        Set<String> allowed = map.indexes(place).stream().map(entry -> entry.index().isin()).collect(Collectors.toSet());
        Set<String> kept = home.priced(map).keySet();
        IndexGuide guide = IndexGuide.bundled();
        Comparator<IndexEntry> order = Comparator.comparingInt(entry -> guide.about(entry.index().isin()).map(IndexGuide.About::place).orElse(guide.size()));
        Map<String, List<IndexEntry>> own = new LinkedHashMap<>(), others = new LinkedHashMap<>();
        for (IndexEntry entry : map.indexes()) {
            boolean stands = home.stands(entry);
            if (!stands && !allowed.contains(entry.index().isin())) continue;
            for (String line : entry.sectors()) (stands ? own : others).computeIfAbsent(line, name -> new ArrayList<>()).add(entry);
        }
        own.values().forEach(entries -> entries.sort(Comparator.comparingInt(BranchBoard::size).reversed().thenComparing(order)));
        others.values().forEach(entries -> entries.sort(order));
        Map<String, List<Company>> companies = new LinkedHashMap<>();
        int unknown = 0;
        for (Company company : companies(map, home, kept)) {
            if (company.sectors().isEmpty() && kept.contains(company.isin())) unknown++;
            for (String line : company.sectors()) companies.computeIfAbsent(line, name -> new ArrayList<>()).add(company);
        }
        List<Shelf> shelves = new ArrayList<>();
        for (String line : map.sectors()) {
            List<Company> its = companies.getOrDefault(line, List.of());
            if (its.isEmpty() && !own.containsKey(line) && !others.containsKey(line)) continue;
            shelves.add(new Shelf(line, own.getOrDefault(line, List.of()), others.getOrDefault(line, List.of()), its, kept(its, kept)));
        }
        return new BranchBoard(home, shelves, kept.size(), unknown);
    }

    private static List<Company> companies(MarketMap map, Home home, Set<String> kept) {
        return map.companies().stream().filter(company -> home.seat(company) || kept.contains(company.isin())).toList();
    }

    /** The companies of one line of business at a place, as its shelf has them. */
    public static List<Company> companies(MarketMap map, Home home, String line) {
        return companies(map, home, home.priced(map).keySet()).stream().filter(company -> company.sectors().contains(line)).toList();
    }

    private static int size(IndexEntry entry) {
        return entry.members().map(list -> list.members().size()).orElse(0);
    }

    private static Set<String> kept(Collection<Company> companies, Set<String> kept) {
        Set<String> found = new LinkedHashSet<>();
        for (Company company : companies) if (kept.contains(company.isin())) found.add(company.isin());
        return found;
    }

    public Optional<Shelf> shelf(String name) {
        return shelves.stream().filter(shelf -> shelf.name().equals(name)).findFirst();
    }
}
