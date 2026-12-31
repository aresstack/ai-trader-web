package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.indexes.BranchGuide;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketScope;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

/**
 * Indexes, sectors, regions, countries and companies from the collected index data, combinable
 * through one {@link Filter}. Immutable; build a new one when the catalog or a composition changes.
 *
 * <p>Where the data comes from: an index's regions and countries are the overview filters Comdirect
 * listed it under. Comdirect tags sector indexes (DAXsector, Dow Jones U.S. …) with no region; where
 * they are at home the {@link IndexGuide} says. For one it does not know, that country (or region) is
 * added which at least {@value #DERIVED_SHARE_PERCENT} % of its collected members share, and the entry
 * says it was derived.
 *
 * <p>Sectors are the lines of business of the {@link BranchGuide}. The {@link IndexGuide} says which one
 * an index stands for; only for an index it does not know Comdirect does. A company's country is its ISIN
 * country, its sectors are those its industry belongs to. Only a company whose industry nobody has written
 * down has those of the sector indexes it is in; one that is in none has no sector rather than a guessed one.
 */
public final class MarketMap {
    static final int DERIVED_SHARE_PERCENT = 80;
    private static final int DERIVED_MIN_MEMBERS = 3;
    /** Comdirect region filters that are categories, not places. */
    private static final Set<String> NON_GEOGRAPHIC = Set.of("Welt", "Rohstoffe");

    /**
     * Text plus optional region, country and sector; null or blank means "all".
     *
     * @param more what the names of Comdirect have no word for: one index, whose companies are meant then, a place such
     *             as the euro area, or a line of business that is several sectors here. {@link OverviewScope} says when.
     */
    public record Filter(String text, String region, String country, String sector, MarketScope more) {
        public static final Filter ALL = new Filter(null, null, null, null, MarketScope.ALL);

        public Filter {
            text = blankToNull(text);
            region = blankToNull(region);
            country = blankToNull(country);
            sector = blankToNull(sector);
        }

        public Filter withText(String value) {
            return new Filter(value, region, country, sector, more);
        }

        /** Another region takes the place of whichever was chosen before; the country stays. */
        public Filter withRegion(String value) {
            return new Filter(text, value, country, sector, more.withPlace(null));
        }

        /** A country within the region; it takes the place of an index. */
        public Filter withCountry(String value) {
            return new Filter(text, region, value, sector, index().isPresent() ? more.withPlace(null) : more);
        }

        public Filter withSector(String value) {
            return new Filter(text, region, country, value, more.withBranch(null));
        }

        /** The same without a place, or with one there is no name for here. */
        public Filter withPlace(MarketScope.Place value) {
            return new Filter(text, null, null, sector, more.withPlace(value));
        }

        /** The same for all lines of business, or for one there is no name for here. */
        public Filter withBranch(MarketScope.Branch value) {
            return new Filter(text, region, country, null, more.withBranch(value));
        }

        /** The index whose companies are meant. */
        public Optional<MarketScope.Place> index() {
            return Optional.ofNullable(more.place()).filter(MarketScope.Place::isIndex);
        }

        /** The place of several countries that is no region of Comdirect. */
        public Optional<MarketScope.Place> area() {
            return Optional.ofNullable(more.place()).filter(place -> !place.isIndex());
        }

        /** The names of the lines of business that are chosen, the narrower ones in a wide one included; null for all. */
        private Set<String> sectors() {
            MarketScope.Branch branch = sector == null ? more.branch() : BranchGuide.bundled().branch(sector).orElse(null);
            if (sector == null && branch == null) return null;
            Set<String> names = new LinkedHashSet<>(branch == null ? List.of() : BranchGuide.bundled().within(branch));
            // One that is no line of business here, or a whole sector an index is listed under.
            names.add(sector != null ? sector : branch.name());
            return names;
        }

        /** True when any choice narrows the result. */
        public boolean narrowing() {
            return text != null || region != null || country != null || sector != null || !more.everything();
        }
    }

    /**
     * One index with its geography and sectors and its newest collected members, if any.
     *
     * @param sectors          the line of business it stands for; empty for one of a whole market
     * @param geographyDerived true when a country or region was derived from the members
     */
    public record IndexEntry(MarketIndex index, List<String> regions, List<String> countries, List<String> sectors,
                             boolean geographyDerived, IndexComposition composition) {
        public Optional<IndexComposition> members() {
            return Optional.ofNullable(composition);
        }

        /** The name people know it by: "DAX" rather than "DAX Performance-Index". */
        public String name() {
            return IndexGuide.bundled().name(index);
        }

        /** Countries if known, otherwise regions, for a compact column. */
        public String geography() {
            return String.join(", ", countries.isEmpty() ? regions : countries);
        }

        /**
         * The index as a place other windows can be narrowed to: its country, else the countries its companies come
         * from, else those of its region; none for one of the whole world whose companies nobody lists.
         */
        public MarketScope.Place place() {
            Set<String> codes = new TreeSet<>();
            countries.forEach(country -> MarketGeography.countryNamed(country).ifPresent(known -> codes.add(known.code())));
            if (codes.isEmpty() && composition != null) {
                composition.members().forEach(member -> MarketGeography.countryOfIsin(member.isin()).ifPresent(known -> codes.add(known.code())));
            }
            if (codes.isEmpty()) regions.forEach(region -> codes.addAll(MarketGeography.codes(region)));
            return MarketScope.Place.index(index.isin(), name(), codes);
        }
    }

    /**
     * A company seen in at least one collected index.
     *
     * @param business its sector and industry; null when nobody has written them down
     * @param sectors  the lines of business it belongs to, the narrowest first
     */
    public record Company(String isin, String name, MarketGeography.Country country, Classified business, List<String> sectors,
                          List<IndexEntry> indexes) {
        public String countryName() {
            return country == null ? isin.substring(0, Math.min(2, isin.length())) : country.name();
        }
    }

    private static final Collator GERMAN = Collator.getInstance(Locale.GERMAN);

    private final IndexCatalog catalog;
    private final List<IndexEntry> entries;
    private final List<Company> companies;
    private final Map<String, Company> byIsin = new HashMap<>();

    private MarketMap(IndexCatalog catalog, List<IndexEntry> entries, List<Company> companies) {
        this.catalog = catalog;
        this.entries = entries;
        this.companies = companies;
        companies.forEach(company -> byIsin.put(company.isin(), company));
    }

    public static MarketMap empty() {
        return new MarketMap(IndexCatalog.empty(), List.of(), List.of());
    }

    /** Build from the catalog and the newest composition per index ISIN, with the shipped sectors and industries. */
    public static MarketMap of(IndexCatalog catalog, Function<String, Optional<IndexComposition>> compositions) {
        return of(catalog, compositions, new StockSectors()::find);
    }

    /** @param businesses the sector and industry of a company by its ISIN, as far as anybody has written them down */
    public static MarketMap of(IndexCatalog catalog, Function<String, Optional<IndexComposition>> compositions, Function<String, Optional<Classified>> businesses) {
        List<IndexEntry> entries = new ArrayList<>();
        for (MarketIndex index : catalog.indexes()) {
            entries.add(entry(index, compositions.apply(index.isin()).orElse(null)));
        }
        Map<String, String> names = new LinkedHashMap<>();
        Map<String, Set<String>> ofIndexes = new HashMap<>();
        Map<String, List<IndexEntry>> memberships = new HashMap<>();
        for (IndexEntry entry : entries) {
            if (entry.composition() == null) continue;
            for (IndexMember member : entry.composition().members()) {
                String isin = member.isin().toUpperCase(Locale.ROOT);
                if (isin.isBlank()) continue;
                names.merge(isin, member.name(), (old, value) -> old.equals(isin) ? value : old);
                List<IndexEntry> in = memberships.computeIfAbsent(isin, key -> new ArrayList<>());
                if (in.isEmpty() || in.getLast() != entry) in.add(entry);
                ofIndexes.computeIfAbsent(isin, key -> new TreeSet<>(GERMAN)).addAll(entry.sectors());
            }
        }
        List<Company> companies = new ArrayList<>();
        for (Map.Entry<String, String> name : names.entrySet()) {
            String isin = name.getKey();
            Classified business = businesses.apply(isin).orElse(null);
            companies.add(new Company(isin, name.getValue(), MarketGeography.countryOfIsin(isin).or(() -> home(memberships.get(isin))).orElse(null),
                    business, sectors(business, ofIndexes.get(isin)), List.copyOf(memberships.get(isin))));
        }
        companies.sort(Comparator.comparing(Company::name, GERMAN));
        return new MarketMap(catalog, List.copyOf(entries), List.copyOf(companies));
    }

    /** For a company whose ISIN names no country anybody knows: that of an index of a single country it is in. */
    private static Optional<MarketGeography.Country> home(List<IndexEntry> memberships) {
        return memberships.stream().filter(entry -> entry.countries().size() == 1).map(entry -> MarketGeography.countryNamed(entry.countries().getFirst())).flatMap(Optional::stream).findFirst();
    }

    /** @param ofIndexes the lines of business of the indexes a company is in, which say little: a builder is in one of all industry */
    private static List<String> sectors(Classified business, Set<String> ofIndexes) {
        if (business == null) return List.copyOf(ofIndexes);
        BranchGuide guide = BranchGuide.bundled();
        List<String> own = guide.of(business);
        // Comdirect may have listed an index under something new; its companies belong to that as well.
        return Stream.concat(own.stream(), ofIndexes.stream().filter(name -> guide.named(name).isEmpty())).toList();
    }

    private static List<String> sectors(MarketIndex index) {
        return IndexGuide.bundled().about(index.isin()).map(about -> about.sector().isEmpty() ? List.<String>of() : List.of(about.sector()))
                .orElseGet(() -> BranchGuide.bundled().lines(index.sectors()));
    }

    private static IndexEntry entry(MarketIndex index, IndexComposition composition) {
        Set<String> regions = new LinkedHashSet<>();
        Set<String> countries = new LinkedHashSet<>();
        if (index.region() != null) classify(index.region(), regions, countries);
        for (String region : index.regions()) classify(region, regions, countries);
        if (regions.isEmpty()) {
            IndexGuide.bundled().about(index.isin()).flatMap(about -> about.heading().home()).ifPresent(home -> classify(home, regions, countries));
        }
        boolean derived = false;
        if (countries.isEmpty() && composition != null && composition.members().size() >= DERIVED_MIN_MEMBERS) {
            List<MarketGeography.Country> memberCountries = composition.members().stream()
                    .map(member -> MarketGeography.countryOfIsin(member.isin()).orElse(null)).toList();
            Optional<MarketGeography.Country> country = dominant(memberCountries, Function.identity());
            if (country.isPresent() && (regions.isEmpty() || regions.contains(country.get().region()))) {
                countries.add(country.get().name());
                regions.add(country.get().region());
                derived = true;
            } else if (regions.isEmpty()) {
                Optional<String> region = dominant(memberCountries, value -> value == null ? null : value.region());
                if (region.isPresent()) {
                    regions.add(region.get());
                    derived = true;
                }
            }
        }
        return new IndexEntry(index, List.copyOf(regions), List.copyOf(countries), sectors(index), derived, composition);
    }

    /** A Comdirect region label that names a country counts as that country within its region. */
    private static void classify(String label, Set<String> regions, Set<String> countries) {
        Optional<MarketGeography.Country> country = MarketGeography.countryNamed(label);
        if (country.isPresent()) {
            countries.add(country.get().name());
            regions.add(country.get().region());
        } else {
            regions.add(label.strip());
        }
    }

    private static <T, K> Optional<K> dominant(Collection<T> values, Function<T, K> key) {
        Map<K, Integer> counts = new HashMap<>();
        for (T value : values) {
            K k = value == null ? null : key.apply(value);
            if (k != null) counts.merge(k, 1, Integer::sum);
        }
        return counts.entrySet().stream().max(Map.Entry.comparingByValue())
                .filter(top -> top.getValue() * 100 >= DERIVED_SHARE_PERCENT * values.size())
                .map(Map.Entry::getKey);
    }

    public IndexCatalog catalog() {
        return catalog;
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public List<IndexEntry> indexes() {
        return entries;
    }

    public Optional<IndexEntry> index(String isin) {
        return entries.stream().filter(entry -> entry.index().isin().equalsIgnoreCase(isin)).findFirst();
    }

    /** A text looks for names, places and lines of business first; only when none has it, for what an index is about. */
    public List<IndexEntry> indexes(Filter filter) {
        List<IndexEntry> found = entries.stream().filter(entry -> matches(entry, filter)).toList();
        return !found.isEmpty() || filter.text() == null ? found : entries.stream().filter(entry -> allowed(entry, filter)
                && containsAll(IndexGuide.bundled().meaning(entry.index().isin()), filter.text())).toList();
    }

    public List<Company> companies() {
        return companies;
    }

    public Optional<Company> company(String isin) {
        return isin == null ? Optional.empty() : Optional.ofNullable(byIsin.get(isin.toUpperCase(Locale.ROOT)));
    }

    public List<Company> companies(Filter filter) {
        return companies.stream().filter(company -> matches(company, filter)).toList();
    }

    /** Indexes whose members are not collected yet, among those the filter selects. */
    public List<IndexEntry> withoutMembers(Filter filter) {
        return behindCompanies(filter).stream().filter(entry -> entry.composition() == null).toList();
    }

    /** The indexes whose members make up the companies of a filter, whatever text it has. */
    public List<IndexEntry> behindCompanies(Filter filter) {
        return filter.index().map(place -> index(place.index()).stream().toList()).orElseGet(() -> indexes(filter.withText(null)));
    }

    /** Indexes that can only be placed in a region once their members are known (Comdirect's sector indexes). */
    public List<IndexEntry> unplaced() {
        return entries.stream().filter(entry -> entry.regions().isEmpty() && entry.composition() == null).toList();
    }

    /** Regions present in the data: geographic ones first, then Comdirect's categories. */
    public List<String> regions() {
        Set<String> present = new LinkedHashSet<>();
        entries.forEach(entry -> present.addAll(entry.regions()));
        companies.forEach(company -> {
            if (company.country() != null) present.add(company.country().region());
        });
        List<String> ordered = new ArrayList<>(MarketGeography.REGIONS.stream().filter(present::contains).toList());
        present.stream().filter(region -> !ordered.contains(region)).sorted(GERMAN).forEach(ordered::add);
        return ordered;
    }

    /** Countries present in the data, within the region or the area the filter names. */
    public List<String> countries(Filter filter) {
        List<String> names = countries(filter.region());
        return filter.area().map(area -> names.stream()
                .filter(name -> MarketGeography.countryNamed(name).filter(country -> area.holds(country.code())).isPresent()).toList()).orElse(names);
    }

    /** Countries present in the data, within one region when given. */
    public List<String> countries(String region) {
        Set<String> names = new TreeSet<>(GERMAN);
        for (IndexEntry entry : entries) {
            for (String country : entry.countries()) {
                if (region == null || MarketGeography.countryNamed(country).map(value -> value.region().equals(region)).orElse(false)) {
                    names.add(country);
                }
            }
        }
        for (Company company : companies) {
            if (company.country() != null && (region == null || company.country().region().equals(region))) names.add(company.country().name());
        }
        return List.copyOf(names);
    }

    /** The lines of business at least one index or company belongs to. */
    public List<String> sectors() {
        Set<String> names = new TreeSet<>(GERMAN);
        entries.forEach(entry -> names.addAll(entry.sectors()));
        companies.forEach(company -> names.addAll(company.sectors()));
        return List.copyOf(names);
    }

    /** Whether everything but the text of the filter allows the index. */
    private static boolean allowed(IndexEntry entry, Filter filter) {
        // The index whose companies are meant stays in the list, among all the others.
        return filter.index().filter(place -> place.index().equalsIgnoreCase(entry.index().isin())).isPresent() || matchesChoice(entry, filter);
    }

    private static boolean matches(IndexEntry entry, Filter filter) {
        if (!allowed(entry, filter)) return false;
        if (filter.text() == null) return true;
        StringBuilder haystack = new StringBuilder(entry.index().name()).append(' ').append(entry.name()).append(' ').append(entry.index().isin());
        entry.regions().forEach(value -> haystack.append(' ').append(value));
        entry.countries().forEach(value -> haystack.append(' ').append(value));
        haystack.append(' ').append(BranchGuide.bundled().words(entry.sectors()));
        return containsAll(haystack.toString(), filter.text());
    }

    private static boolean matchesChoice(IndexEntry entry, Filter filter) {
        if (filter.region() != null && !entry.regions().contains(filter.region())) return false;
        if (filter.country() != null && !entry.countries().contains(filter.country())) return false;
        Set<String> sectors = filter.sectors();
        if (sectors != null && entry.sectors().stream().noneMatch(sectors::contains)) return false;
        return filter.area().map(area -> within(entry, area)).orElse(true);
    }

    /**
     * Whether an index is one of an area: its country is, or nearly all of its companies come from there. As long as
     * nobody has read them, a region decides that lies in the area for the most part.
     */
    private static boolean within(IndexEntry entry, MarketScope.Place area) {
        if (!entry.countries().isEmpty()) {
            return entry.countries().stream().anyMatch(name -> MarketGeography.countryNamed(name).filter(country -> area.holds(country.code())).isPresent());
        }
        IndexComposition list = entry.composition();
        if (list != null && !list.members().isEmpty()) {
            long inside = list.members().stream().filter(member -> MarketGeography.countryOfIsin(member.isin())
                    .filter(country -> area.holds(country.code())).isPresent()).count();
            return inside * 100 >= (long) DERIVED_SHARE_PERCENT * list.members().size();
        }
        return entry.regions().stream().map(MarketGeography::codes).anyMatch(codes -> !codes.isEmpty()
                && codes.stream().filter(area::holds).count() * 3 >= codes.size() * 2L);
    }

    private static boolean matches(Company company, Filter filter) {
        if (filter.region() != null && !inRegion(company, filter.region())) return false;
        if (filter.country() != null && (company.country() == null || !company.country().name().equals(filter.country()))) return false;
        if (!inSector(company, filter)) return false;
        if (filter.area().filter(area -> company.country() == null || !area.holds(company.country().code())).isPresent()) return false;
        if (filter.index().filter(place -> company.indexes().stream().noneMatch(entry -> entry.index().isin().equalsIgnoreCase(place.index()))).isPresent()) {
            return false;
        }
        if (filter.text() == null) return true;
        StringBuilder haystack = new StringBuilder(company.name()).append(' ').append(company.isin()).append(' ').append(company.countryName());
        company.sectors().forEach(value -> haystack.append(' ').append(value));
        return containsAll(haystack.toString(), filter.text());
    }

    /** What another window has chosen can be narrower than any line of business here: then the company's own industry decides. */
    private static boolean inSector(Company company, Filter filter) {
        if (filter.sector() != null) return company.sectors().contains(filter.sector());
        MarketScope.Branch branch = filter.more().branch();
        if (branch == null) return true;
        return company.business() != null ? BranchGuide.holds(branch, company.business()) : company.sectors().stream().anyMatch(filter.sectors()::contains);
    }

    /** Geographic regions by the company's own country; "Welt" and "Rohstoffe" by membership in such an index. */
    private static boolean inRegion(Company company, String region) {
        if (NON_GEOGRAPHIC.contains(region)) return company.indexes().stream().anyMatch(entry -> entry.regions().contains(region));
        return company.country() != null && company.country().region().equals(region);
    }

    private static boolean containsAll(String haystack, String text) {
        String lower = haystack.toLowerCase(Locale.ROOT);
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("\\s+")).filter(token -> !token.isEmpty()).allMatch(lower::contains);
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
