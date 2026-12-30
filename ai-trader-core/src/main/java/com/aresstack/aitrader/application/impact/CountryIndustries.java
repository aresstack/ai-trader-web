package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Which industries shape a country, read from its large companies: what the globe colours, what its icons stand for and
 * which companies are behind them. The companies are the members of a country's index where the application knows one, and
 * a list of its own elsewhere.
 *
 * <p>There are no market values behind it. A company counts by its rough size, so one Novo Nordisk weighs more than five
 * small shipping companies, and a share of an industry is never more exact than that.
 */
public final class CountryIndustries {
    /** With fewer known companies than this a country says nothing about its industries. */
    public static final int ENOUGH = 5;
    /** So many times the usual share makes an industry typical of a country. */
    private static final double TYPICAL = 1.3;
    /** Among many companies two of the same trade are chance, among few they are not. */
    private static final int SHORT_LIST = 25;
    private static final int GIANT = 8, SMALLEST = 3;
    /** An industry of the impact chain belongs to a choice when at least this part of its companies does. */
    private static final double BELONGS = 0.3;

    /**
     * A large company of a country.
     *
     * @param isin     empty where the table has none; such a company can be looked up by its name only
     * @param size     0 one of the most valuable of the world, 1 known worldwide, 2 large, 3 smaller
     * @param industry name of the company directory; empty when nobody knows it
     * @param sector   null when nobody knows it
     */
    public record Firm(String isin, String name, String country, int size, String industry, Sector sector) {
        /** How much it counts among the companies of its country: a giant as much as eight small ones. */
        public int weight() {
            return GIANT >> size;
        }
    }

    /**
     * An industry group within a country.
     *
     * @param firms   the largest first
     * @param percent how much of the country's large companies it is, by their rough size
     * @param usual   the same as an average over all countries
     * @param typical whether the country is known for it: clearly more than usual, and not because of one small company
     */
    public record Part(IndustryGroup group, List<Firm> firms, double percent, double usual, boolean typical) {
    }

    /**
     * @param basis   which companies stand for the country, "Nikkei 225"
     * @param firms   the largest first
     * @param parts   the largest first, companies without an industry last
     * @param typical the groups the country is known for, the most striking first; empty when there are too few companies
     */
    public record Country(String code, String basis, List<Firm> firms, List<Part> parts, List<Part> typical) {
        /** Whether there are enough companies to speak of the country's industries. */
        public boolean known() {
            return firms.size() >= ENOUGH;
        }

        public List<Firm> firms(IndustryChoice choice) {
            return firms.stream().filter(choice::fits).toList();
        }

        /** How much of the country's large companies the choice is, by their rough size. */
        public double percent(IndustryChoice choice) {
            return CountryIndustries.percent(firms(choice), firms);
        }
    }

    private final Map<String, Country> countries = new LinkedHashMap<>();
    private final Map<String, Firm> byIsin = new LinkedHashMap<>();
    private final IndustryGroups groups;
    private final Companies companies;

    /** The companies shipped with the application. */
    public static CountryIndustries bundled(Companies companies, StockSectors sectors) {
        return new CountryIndustries(TableFile.rows("world-companies.tsv", 5), lists(), companies, List.of(), sectors::find, IndustryGroups.bundled());
    }

    /**
     * The same with the invented companies of the demo mode. They count as the smallest of the country they are at home in,
     * so every country still looks the way it is.
     */
    public static CountryIndustries withInvented(Companies companies, Companies invented, StockSectors sectors) {
        return new CountryIndustries(TableFile.rows("world-companies.tsv", 5), lists(), companies, invented.all(), sectors::find, IndustryGroups.bundled());
    }

    private static Map<String, String> lists() {
        Map<String, String> lists = new LinkedHashMap<>();
        for (String[] row : TableFile.rows("company-lists.tsv", 2)) lists.put(row[0], row[1]);
        return lists;
    }

    /**
     * @param rows      country, ISIN or "-", name, size and the industry where the sectors know none
     * @param lists     which companies stand for a country, by its code
     * @param companies the companies of the impact chain; those the rows do not name are added to their home country
     * @param invented  companies that exist only here; they come last in their country
     */
    CountryIndustries(List<String[]> rows, Map<String, String> lists, Companies companies, Collection<Company> invented,
                      Function<String, Optional<Classified>> sectors, IndustryGroups groups) {
        this.groups = groups;
        this.companies = companies;
        Map<String, List<Firm>> found = new LinkedHashMap<>();
        for (String[] row : rows) {
            String isin = row[1].equals("-") ? "" : row[1].toUpperCase(Locale.ROOT);
            add(found, firm(isin, row[2], row[0], Integer.parseInt(row[3]), row[4], sectors));
        }
        companies.all().stream().filter(company -> !byIsin.containsKey(company.isin()))
                .sorted(Comparator.comparingInt(Company::size).thenComparing(Company::name))
                .forEach(company -> add(found, firm(company.isin(), plainName(company.name()), company.home(), company.size(), "", sectors)));
        for (Company company : invented) add(found, firm(company.isin(), company.name(), company.home(), SMALLEST, "", sectors));
        // Within a size the order of the table stays: it is the finer guess.
        found.values().forEach(firms -> firms.sort(Comparator.comparingInt(Firm::size)));
        Map<IndustryGroup, Double> usual = usual(found.values());
        found.forEach((code, firms) -> countries.put(code, country(code, lists.getOrDefault(code, "bekannte große Firmen"), firms, usual)));
    }

    private void add(Map<String, List<Firm>> found, Firm firm) {
        List<Firm> firms = found.computeIfAbsent(firm.country(), code -> new ArrayList<>());
        // A second listing or share class is the same company; it is found, but does not count again.
        boolean there = firms.stream().anyMatch(other -> other.name().equals(firm.name()));
        if (!there) firms.add(firm);
        if (!firm.isin().isEmpty()) byIsin.putIfAbsent(firm.isin(), firm);
    }

    private Firm firm(String isin, String name, String country, int size, String written, Function<String, Optional<Classified>> sectors) {
        Classified known = isin.isEmpty() ? null : sectors.apply(isin).orElse(null);
        String industry = written.isEmpty() && known != null ? known.industry() : written;
        if (!industry.isEmpty() && groups.of(industry).unknown()) industry = usualName(industry);
        Sector sector = known != null ? known.sector() : StockSectors.sectorOf(industry).orElse(null);
        return new Firm(isin, name, country, size, industry, sector);
    }

    /** The directory's name for an industry somebody else calls differently, "Fahrzeugbau" for the makers of cars. */
    private String usualName(String industry) {
        return groups.named(industry).filter(choice -> choice.sector() == null)
                .map(choice -> choice.industries().size() == 1 ? choice.industries().iterator().next() : first(choice)).orElse("");
    }

    private String first(IndustryChoice choice) {
        return groups.all().stream().filter(group -> group.label().equals(choice.label())).findFirst().map(group -> group.industries().getFirst()).orElse("");
    }

    /** "Alphabet C", "Fox B", "ASML (US)" are the companies people know without the letter. */
    private static String plainName(String name) {
        return name.replaceFirst("( [A-C]| \\(US\\))$", "");
    }

    // ── What is typical ─────────────────────────────────────────

    private static double percent(Collection<Firm> some, Collection<Firm> all) {
        int whole = all.stream().mapToInt(Firm::weight).sum();
        return whole == 0 ? 0 : 100.0 * some.stream().mapToInt(Firm::weight).sum() / whole;
    }

    private Map<IndustryGroup, List<Firm>> grouped(List<Firm> firms) {
        Map<IndustryGroup, List<Firm>> parts = new LinkedHashMap<>();
        for (Firm firm : firms) parts.computeIfAbsent(groups.of(firm.industry()), group -> new ArrayList<>()).add(firm);
        return parts;
    }

    /** The average share of each group. Every country counts the same: the question is what a usual country looks like. */
    private Map<IndustryGroup, Double> usual(Collection<List<Firm>> all) {
        List<List<Firm>> known = all.stream().filter(firms -> firms.size() >= ENOUGH).toList();
        Map<IndustryGroup, Double> usual = new LinkedHashMap<>();
        for (List<Firm> firms : known) {
            grouped(firms).forEach((group, some) -> usual.merge(group, percent(some, firms) / known.size(), Double::sum));
        }
        return usual;
    }

    private Country country(String code, String basis, List<Firm> firms, Map<IndustryGroup, Double> usual) {
        List<Part> parts = new ArrayList<>();
        grouped(firms).forEach((group, some) -> parts.add(part(group, some, firms, usual.getOrDefault(group, 0.0))));
        parts.sort(Comparator.comparing((Part part) -> part.group().unknown()).thenComparing(Comparator.comparingDouble(Part::percent).reversed()));
        List<Part> typical = parts.stream().filter(Part::typical).sorted(Comparator.comparingDouble(CountryIndustries::striking).reversed()).toList();
        return new Country(code, basis, List.copyOf(firms), List.copyOf(parts), typical);
    }

    private static Part part(IndustryGroup group, List<Firm> some, List<Firm> firms, double usual) {
        double percent = percent(some, firms);
        int needed = firms.size() <= SHORT_LIST ? 2 : 3;
        boolean enough = some.size() >= needed || some.stream().mapToInt(Firm::weight).sum() >= GIANT;
        boolean typical = !group.rest() && firms.size() >= ENOUGH && enough && percent >= TYPICAL * usual;
        return new Part(group, List.copyOf(some), percent, usual, typical);
    }

    /** Large and far above the usual counts most: neither the banks every country has nor a rare trade with two companies. */
    private static double striking(Part part) {
        return part.percent() * Math.log(part.percent() / part.usual());
    }

    // ── Questions ───────────────────────────────────────────────

    public Collection<Country> countries() {
        return List.copyOf(countries.values());
    }

    public Optional<Country> country(String code) {
        return Optional.ofNullable(countries.get(code));
    }

    public Optional<Firm> firm(String isin) {
        return Optional.ofNullable(isin == null ? null : byIsin.get(isin.strip().toUpperCase(Locale.ROOT)));
    }

    public IndustryGroups groups() {
        return groups;
    }

    /** The countries an industry has the most weight in, the strongest first; those without a company of it are left out. */
    public List<Country> strongest(IndustryChoice choice) {
        return countries.values().stream().filter(country -> country.known() && country.percent(choice) > 0)
                .sorted(Comparator.comparingDouble((Country country) -> country.percent(choice)).reversed()).toList();
    }

    /**
     * The industries of the impact chain a choice is made of, by their codes. The chain has its own, finer industries, so
     * the companies both know tell which of them are meant.
     */
    public Set<String> chain(IndustryChoice choice) {
        Set<String> codes = new HashSet<>();
        for (Industry industry : companies.industries().all()) {
            List<Company> all = companies.in(industry.code());
            // Whoever only does a part of the business there says little about it, unless there is nobody else.
            List<Company> mainly = all.stream().filter(company -> company.main().equals(industry.code())).toList();
            List<Firm> firms = (mainly.isEmpty() ? all : mainly).stream().map(company -> byIsin.get(company.isin())).filter(Objects::nonNull).toList();
            if (!firms.isEmpty() && firms.stream().filter(choice::fits).count() >= BELONGS * firms.size()) codes.add(industry.code());
        }
        return codes;
    }

    /** The average share of an industry over all countries. */
    public double usual(IndustryChoice choice) {
        return countries.values().stream().filter(Country::known).mapToDouble(country -> country.percent(choice)).average().orElse(0);
    }
}
