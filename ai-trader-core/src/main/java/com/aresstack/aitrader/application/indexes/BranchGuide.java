package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.events.IndustryNames;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * The lines of business of the market overview: what each is called, which companies belong to it, and under which name
 * comdirect lists its indexes.
 *
 * <p>Comdirect sorts its indexes into seventeen lines that do not fit them everywhere: builders stand below
 * "Kommunikation", utilities below "Energie", three American indexes nowhere at all. So the {@link IndexGuide} says which
 * line an index stands for, and a company belongs to the lines its industry is in, whichever index it is a member of.
 */
public final class BranchGuide {
    private static final String RESOURCE = "branch-guide.tsv", WHOLE = "*";

    /**
     * One line of business.
     *
     * @param branch     what all windows with a list understand by it
     * @param industries its industries by the names of the {@link CompanyDirectory}; for a whole sector those that are usually in it
     * @param words      what else somebody may call it
     */
    public record Business(Branch branch, Set<String> industries, List<String> words) {
        public Business {
            industries = Set.copyOf(industries);
            words = List.copyOf(words);
        }

        public String name() {
            return branch.name();
        }

        /** Whether a company of this sector and industry belongs to it. */
        private boolean holds(Kind company) {
            return branch.holds(company.sector(), company.industry())
                    // Of some companies nobody knows more than their sector.
                    || company.industry().equals(company.sector().label()) && industries.containsAll(industriesOf(company.sector()));
        }
    }

    /** What decides about the lines of business of a company; the industry by its own name. */
    private record Kind(Sector sector, String industry) {
        static Kind of(Classified company) {
            String own = IndustryNames.of(company.industry());
            return new Kind(company.sector(), own.isEmpty() ? company.industry() : own);
        }
    }

    private static final class Bundled {
        private static final BranchGuide GUIDE = read();
    }

    /** The industries that are usually in a sector. */
    private static final class Usual {
        private static final Map<Sector, Set<String>> INDUSTRIES = CompanyDirectory.bundled().industries().stream().filter(industry -> StockSectors.sectorOf(industry).isPresent())
                .collect(Collectors.groupingBy(industry -> StockSectors.sectorOf(industry).orElseThrow(), Collectors.toUnmodifiableSet()));
    }

    private final Map<String, Business> known = new LinkedHashMap<>();
    /** The lines of business by what comdirect calls them. */
    private final Map<String, Business> listed = new LinkedHashMap<>();
    private final Map<Kind, List<String>> ofCompany = new ConcurrentHashMap<>();
    private final Map<Branch, List<String>> within = new ConcurrentHashMap<>();

    private BranchGuide(List<String> lines) {
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", -1);
            if (parts.length != 4) throw new IllegalStateException("Unlesbare Zeile im Verzeichnis der Branchen: " + line);
            Business business = new Business(branch(parts[0], parts[1]), parts[1].equals(WHOLE) ? industriesOf(sector(parts[0])) : split(parts[1], ","), List.copyOf(split(parts[3], "\\|")));
            if (known.putIfAbsent(business.name(), business) != null) throw new IllegalStateException("Doppelt im Verzeichnis der Branchen: " + business.name());
            for (String name : split(parts[2], "\\|")) if (listed.putIfAbsent(name, business) != null) throw new IllegalStateException("Doppelt im Verzeichnis der Branchen: " + name);
        }
    }

    private static Set<String> split(String text, String by) {
        return Stream.of(text.split(by)).map(String::strip).filter(part -> !part.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    private static Sector sector(String name) {
        return Sector.of(name).orElseThrow(() -> new IllegalStateException("Kein Sektor im Verzeichnis der Branchen: " + name));
    }

    private static Branch branch(String name, String industries) {
        if (industries.equals(WHOLE)) return Branch.of(sector(name));
        Set<String> own = split(industries, ",");
        Set<Sector> sectors = own.stream().map(industry -> StockSectors.sectorOf(industry)
                .orElseThrow(() -> new IllegalStateException("Unbekannt im Verzeichnis der Branchen: " + industry))).collect(Collectors.toSet());
        return new Branch(name, sectors.size() == 1 ? sectors.iterator().next() : null, own);
    }

    /** The guide shipped with the application; read on first use. */
    public static BranchGuide bundled() {
        return Bundled.GUIDE;
    }

    private static BranchGuide read() {
        try (InputStream in = BranchGuide.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Verzeichnis der Branchen fehlt: " + RESOURCE);
            return new BranchGuide(new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8)).lines().toList());
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** All of them in alphabetical order. */
    public List<Business> all() {
        return List.copyOf(known.values());
    }

    public Optional<Business> named(String name) {
        return name == null ? Optional.empty() : Optional.ofNullable(known.get(name));
    }

    /** What a name of the overview means to other windows; a whole sector also when it is no line of its own here. */
    public Optional<Branch> branch(String name) {
        return named(name).map(Business::branch).or(() -> Sector.of(name).map(Branch::of));
    }

    /** The lines of business of an index the {@link IndexGuide} does not know, by those comdirect lists it under; a new one keeps its name. */
    public List<String> lines(List<String> listedUnder) {
        return listedUnder.stream().map(name -> listed.containsKey(name) ? listed.get(name).name() : name).distinct().toList();
    }

    /** The lines of business a company belongs to, the narrowest first: "Biotech" before "Pharma und Gesundheit". */
    public List<String> of(Classified company) {
        return ofCompany.computeIfAbsent(Kind.of(company), kind -> known.values().stream().filter(business -> business.holds(kind))
                .sorted(Comparator.comparingInt(business -> business.industries().size())).map(Business::name).toList());
    }

    /** Whether a company belongs to what another window has chosen. */
    public static boolean holds(Branch branch, Classified company) {
        Kind kind = Kind.of(company);
        return branch.holds(kind.sector(), kind.industry());
    }

    /** The line of business that means exactly this. */
    public Optional<Business> exactly(Branch branch) {
        Set<String> asked = industries(branch);
        return known.values().stream().filter(business -> business.industries().equals(asked)).findFirst();
    }

    /**
     * The lines of business that make up what was chosen here or in another window: all whose companies belong to it for the
     * better part, so that "Technologie" has those for chips and for software, too. What is smaller than any line of the
     * overview, such as "Fluggesellschaften", is the line it is in.
     */
    public List<String> within(Branch branch) {
        return within.computeIfAbsent(branch, asked -> {
            List<String> most = known.values().stream().filter(business -> mostly(business, asked)).map(Business::name).toList();
            return !most.isEmpty() ? most : known.values().stream().filter(business -> industries(asked).stream().anyMatch(business.industries()::contains))
                    .min(Comparator.comparingInt(business -> business.industries().size())).map(Business::name).stream().toList();
        });
    }

    private static boolean mostly(Business business, Branch branch) {
        List<Classified> companies = StockSectors.shipped().stream().filter(company -> business.holds(Kind.of(company))).toList();
        return companies.stream().filter(company -> holds(branch, company)).count() * 2 >= Math.max(1, companies.size());
    }

    private static Set<String> industries(Branch branch) {
        return branch.industries().isEmpty() ? industriesOf(branch.sector()) : branch.industries();
    }

    private static Set<String> industriesOf(Sector sector) {
        return Usual.INDUSTRIES.getOrDefault(sector, Set.of());
    }

    /** Whether somebody who writes this may mean the line of business of that name: each word is in one of its names. */
    public boolean called(String name, String text) {
        return mentions(words(List.of(name)), text);
    }

    /** Whether each word somebody writes is in these names; the sign in "Essen & Trinken" is none. */
    public static boolean mentions(String names, String text) {
        String all = names.toLowerCase(Locale.ROOT);
        return Stream.of(text.toLowerCase(Locale.ROOT).split("\\s+")).filter(word -> !word.isEmpty() && !word.equals("&")).allMatch(all::contains);
    }

    /** The names and all other words for these lines of business, to look for a text in. */
    public String words(Collection<String> names) {
        return names.stream().flatMap(name -> Stream.concat(Stream.of(name), named(name).stream().flatMap(business -> business.words().stream()))).collect(Collectors.joining(" "));
    }
}
