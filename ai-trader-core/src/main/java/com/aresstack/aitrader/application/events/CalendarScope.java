package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.impact.IndustryChoice;
import com.aresstack.aitrader.application.impact.IndustryGroup;
import com.aresstack.aitrader.application.impact.IndustryGroups;
import com.aresstack.aitrader.application.impact.WorldScope;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.LeadIndexes;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.text.Collator;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Where a date of the calendar belongs, to which countries and to which line of business. So the calendar goes by what is
 * chosen in the windows linked with it ({@link MarketScope}), and whoever asks for the reports of chip makers gets them.
 *
 * <p>A company belongs to the country its business is run from and to the one its share is at home in, a company nobody
 * has looked at yet to the one that gave out its ISIN. A warrant belongs where the share behind it does. Economic figures,
 * central banks, politics and closed exchanges belong to their countries and to no line of business; what concerns the
 * euro area concerns each of its countries.
 *
 * <p>It answers from lists at hand and never waits, but the first question reads them: that belongs on a worker.
 */
public final class CalendarScope {
    /** An index that is spread over many countries still has its home in those that so many of its members come from. */
    private static final double AT_HOME = 0.1;
    /** So many places stand at the top of {@link #places}, whether something happens there or not. */
    public static final int ALWAYS = 3;
    /** A date named for more countries than this is one of a part of the world. */
    private static final int COUNTRIES_OF_ONE_DATE = 3;
    private static final String USA = "US", GERMANY = "DE", EUROPE = "Europa";
    private static final Comparator<String> ALPHABET = Comparator.comparing(name -> name, Collator.getInstance(Locale.GERMAN)::compare);

    /**
     * What is known about companies. Every answer comes at once, and it may be none.
     *
     * @param isinOfTicker ISIN of a US ticker; empty or null when nobody knows it
     * @param classified   sector and industry by ISIN
     * @param companies    the company behind an ISIN with the country it is run from
     * @param members      ISINs of the companies in an index, by the ISIN of the index; empty while they are not known
     * @param links        what is behind a warrant
     */
    public record Knowledge(Function<String, String> isinOfTicker, Function<String, Optional<Classified>> classified,
                            Function<String, Optional<Company>> companies, Function<String, Set<String>> members, InstrumentLinks links) {
        public Knowledge {
            Objects.requireNonNull(isinOfTicker, "isinOfTicker");
            Objects.requireNonNull(classified, "classified");
            Objects.requireNonNull(companies, "companies");
            Objects.requireNonNull(members, "members");
            Objects.requireNonNull(links, "links");
        }

        /** The lists the application ships with, for places without a broker, own values and indexes. */
        public static Knowledge bundled() {
            return new Knowledge(ticker -> "", new StockSectors()::find, CalendarScope::shipped, index -> Set.of(), InstrumentLinks.direct());
        }
    }

    /**
     * A place or a line of business the dates can be narrowed to.
     *
     * @param dates how many of them belong to it
     */
    public record Option<T>(T value, String name, int dates) {
    }

    /**
     * Where one date belongs.
     *
     * @param isins     of the company it is about, or of what is behind a warrant
     * @param countries ISO codes, for a company the one it is run from first
     * @param worldwide it is about no country in particular
     * @param company   whether a line of business can be told at all
     */
    private record Home(Set<String> isins, Set<String> countries, boolean worldwide, boolean company, Sector sector, String industry) {
        static final Home UNKNOWN = new Home(Set.of(), Set.of(), false, true, null, "");
    }

    /**
     * What a place takes in.
     *
     * @param members   ISINs of the companies in an index; empty for a country, and for an index nobody knows the members of
     * @param countries ISO codes; empty when nobody can say, and then nothing is left out by country
     */
    private record Reach(String index, Set<String> members, Set<String> countries) {
        boolean holds(Home home) {
            if (home.company() && !members.isEmpty()) return home.isins().contains(index) || home.isins().stream().anyMatch(members::contains);
            return countries.isEmpty() || home.worldwide() || home.countries().stream().anyMatch(countries::contains);
        }
    }

    /** Read when first needed: thousands of lines nobody waits for at the start of the program. */
    private static final class Shipped {
        static final WorldCountries COUNTRIES = WorldCountries.bundled(HeadlinePlaces.bundled());
        static final WorldScope WORDS = new WorldScope(COUNTRIES);
        static final Companies COMPANIES = Companies.bundled(Industries.bundled());
        /** The country an index stands for, by the ISIN of the index. */
        static final Map<String, String> LEAD = LeadIndexes.bundled().stream().collect(Collectors.toMap(LeadIndex::isin, LeadIndex::countryCode, (one, other) -> one));
        static final CalendarScope SCOPE = new CalendarScope(Knowledge.bundled());
    }

    private final Knowledge knowledge;
    /** The countries behind the names the sources write. */
    private final Map<String, WorldCountries.Place> named = new ConcurrentHashMap<>();

    public CalendarScope(Knowledge knowledge) {
        this.knowledge = Objects.requireNonNull(knowledge, "knowledge");
    }

    /** By the lists the application ships with alone. */
    public static CalendarScope standard() {
        return Shipped.SCOPE;
    }

    /** A company of the shipped list, by its ISIN. */
    public static Optional<Company> shipped(String isin) {
        return Shipped.COMPANIES.find(isin);
    }

    // ── Which dates belong to what is chosen ────────────────────

    /** The dates that belong to what is chosen, in the order they come in. */
    public List<CalendarItem> narrow(List<CalendarItem> items, MarketScope scope) {
        return scope.everything() ? items : items.stream().filter(within(scope)).toList();
    }

    /** Whether a date belongs to what is chosen. A date without a line of business belongs to none of them. */
    public Predicate<CalendarItem> within(MarketScope scope) {
        if (scope.everything()) return item -> true;
        Predicate<Home> holds = holds(scope);
        return item -> holds.test(home(item));
    }

    private Predicate<Home> holds(MarketScope scope) {
        Reach reach = scope.place() == null ? null : reach(scope.place());
        Branch branch = scope.branch();
        return home -> (reach == null || reach.holds(home)) && (branch == null || home.company() && branch.holds(home.sector(), home.industry()));
    }

    private Reach reach(Place place) {
        if (!place.isIndex()) return new Reach("", Set.of(), place.countries());
        Set<String> members = knowledge.members().apply(place.index());
        Set<String> home = main(members);
        if (home.isEmpty() && Shipped.LEAD.containsKey(place.index())) home = Set.of(Shipped.LEAD.get(place.index()));
        return new Reach(place.index(), members, home.isEmpty() ? place.countries() : home);
    }

    /** The countries whose figures move an index: a few Irish companies do not make the Nasdaq wait for a date from Dublin. */
    private Set<String> main(Set<String> members) {
        Map<String, Integer> counted = new HashMap<>();
        for (String isin : members) company(Set.of(isin), "", false).countries().stream().findFirst().ifPresent(country -> counted.merge(country, 1, Integer::sum));
        return counted.entrySet().stream().filter(entry -> entry.getValue() >= AT_HOME * members.size()).map(Map.Entry::getKey).collect(Collectors.toUnmodifiableSet());
    }

    // ── Where a date belongs ────────────────────────────────────

    private Home home(CalendarItem item) {
        if (item.group() == CalendarItem.Group.PRODUCT_END) return item.own() == null ? Home.UNKNOWN : home(item.own());
        return item.group().company() ? company(item.entries().stream().map(CalendarEntry::subject).toList()) : general(item);
    }

    private Home home(OwnValue value) {
        Instrument instrument = value.instrument();
        if (instrument == null) return company(value.keys().stream().map(key -> Isin.valid(key) ? EventSubject.ofIsin(key) : EventSubject.ofSymbol(key)).toList());
        EventSubject company = knowledge.links().company(instrument);
        // The number of a warrant says where it was issued and nothing about what moves it.
        if (company.isin().equalsIgnoreCase(instrument.isin()) && knowledge.links().of(instrument).product()) return Home.UNKNOWN;
        return company(List.of(company));
    }

    /** @param names the same company as every source knows it */
    private Home company(List<EventSubject> names) {
        Set<String> isins = names.stream().map(EventSubject::isin).filter(isin -> !isin.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
        Set<String> tickers = names.stream().map(EventSubject::symbol).filter(symbol -> !symbol.isEmpty()).collect(Collectors.toCollection(LinkedHashSet::new));
        if (isins.isEmpty()) tickers.stream().map(knowledge.isinOfTicker()).filter(isin -> isin != null && !isin.isBlank()).forEach(isins::add);
        String industry = names.stream().map(EventSubject::industry).map(IndustryNames::of).filter(name -> !name.isEmpty()).findFirst().orElse("");
        return company(isins, industry, !tickers.isEmpty());
    }

    /**
     * @param industry what a source says it does, in the words of the program
     * @param american whether its share is traded in the USA, which is what a ticker says
     */
    private Home company(Set<String> isins, String industry, boolean american) {
        Set<String> countries = new LinkedHashSet<>();
        Company known = isins.stream().map(knowledge.companies()).flatMap(Optional::stream).findFirst().orElse(null);
        if (known != null) {
            countries.add(known.home());
            if (known.market() == Company.Market.US) countries.add(USA);
            if (known.market() == Company.Market.DE) countries.add(GERMANY);
        } else {
            // A company registered on the Caymans does its business anywhere but there.
            isins.stream().map(MarketGeography::countryOfIsin).flatMap(Optional::stream).filter(country -> !country.region().equals(MarketGeography.OFFSHORE))
                    .map(MarketGeography.Country::code).forEach(countries::add);
            if (american) countries.add(USA);
        }
        Classified classified = isins.stream().map(knowledge.classified()).flatMap(Optional::stream).findFirst().orElse(null);
        String own = classified == null ? "" : IndustryNames.of(classified.industry()), work = own.isEmpty() ? industry : own;
        return new Home(isins, countries, false, true, classified == null ? StockSectors.sectorOf(work).orElse(null) : classified.sector(), work);
    }

    private Home general(CalendarItem item) {
        Set<String> countries = new LinkedHashSet<>();
        List<String> names = Stream.concat(Stream.of(item.country()), item.entries().stream().map(entry -> EventCountries.name(entry.subject().country())))
                .filter(name -> !name.isBlank()).distinct().toList();
        boolean worldwide = names.isEmpty();
        for (String name : names) {
            WorldCountries.Place place = named.computeIfAbsent(name, Shipped.COUNTRIES::place);
            worldwide |= place.everywhere();
            countries.addAll(place.codes());
        }
        return new Home(Set.of(), countries, worldwide, false, null, "");
    }

    /** The industry of the company a date is about, in the words of the program; empty when it has none or nobody knows it. */
    public String industry(CalendarItem item) {
        return home(item).industry();
    }

    // ── What there is to choose ─────────────────────────────────

    /**
     * The USA, Germany and Europe, which are always there ({@link #ALWAYS}), then the other countries some dates belong to, by name.
     *
     * @param counted which of the dates count; a place none of these belongs to is named all the same, with 0
     */
    public List<Option<Place>> places(Collection<CalendarItem> items, Predicate<CalendarItem> counted) {
        List<Home> counting = new ArrayList<>();
        Set<String> present = new LinkedHashSet<>();
        for (CalendarItem item : items) {
            Home home = home(item);
            if (counted.test(item)) counting.add(home);
            if (home.company()) home.countries().stream().findFirst().ifPresent(present::add);
            else if (home.countries().size() <= COUNTRIES_OF_ONE_DATE) present.addAll(home.countries());
        }
        present.removeIf(code -> Shipped.COUNTRIES.country(code).isEmpty());
        List<Place> places = new ArrayList<>(List.of(country(USA), country(GERMANY), Shipped.WORDS.place(Shipped.COUNTRIES.place(EUROPE))));
        present.removeAll(Set.of(USA, GERMANY));
        present.stream().map(CalendarScope::country).sorted(Comparator.comparing(Place::name, ALPHABET)).forEach(places::add);
        return places.stream().map(place -> {
            Predicate<Home> holds = holds(MarketScope.ALL.withPlace(place));
            return new Option<>(place, place.name(), (int) counting.stream().filter(holds).count());
        }).toList();
    }

    private static Place country(String code) {
        return Shipped.WORDS.place(Shipped.COUNTRIES.place(code));
    }

    /**
     * The lines of business in the words of the whole program, by name: always the same ones, also those none of the dates
     * belongs to. A group that says nothing in particular, such as "Mischkonzerne", is there with its dates only.
     *
     * @param counted which of the dates count; a line of business none of these belongs to is named with 0
     */
    public List<Option<Branch>> branches(Collection<CalendarItem> items, Predicate<CalendarItem> counted) {
        Map<IndustryGroup, Integer> groups = new LinkedHashMap<>();
        IndustryGroups.bundled().all().stream().filter(group -> !group.rest()).forEach(group -> groups.put(group, 0));
        for (CalendarItem item : items) {
            Home home = home(item);
            IndustryGroup group = home.company() ? IndustryGroups.bundled().of(home.industry()) : IndustryGroup.UNKNOWN;
            if (!group.unknown()) groups.merge(group, counted.test(item) ? 1 : 0, Integer::sum);
        }
        return groups.entrySet().stream().map(entry -> new Option<>(Shipped.WORDS.branch(IndustryChoice.of(entry.getKey())), entry.getKey().label(), entry.getValue()))
                .sorted(Comparator.comparing(Option::name, ALPHABET)).toList();
    }

    /**
     * What somebody means by the words for a place and a line of business, e.g. "Japan" or "DE" and "Halbleiter" or "Technologie".
     *
     * @param place    a country, a part of the world; blank for the whole world
     * @param industry a line of business or a sector; blank for all of them
     * @throws IllegalArgumentException with what there is in its message when nobody knows one of them
     */
    public static MarketScope named(String place, String industry) {
        WorldCountries.Place where = Shipped.COUNTRIES.place(place);
        if (!where.known()) throw new IllegalArgumentException("Den Ort „" + place + "“ kenne ich nicht. Nenne ein Land (Name oder ISO-Code) oder eine Region.");
        if (industry.isBlank()) return MarketScope.ALL.withPlace(Shipped.WORDS.place(where));
        IndustryChoice what = IndustryGroups.bundled().named(industry).orElseThrow(() -> new IllegalArgumentException(
                "Die Branche „" + industry + "“ kenne ich nicht. Es gibt: " + String.join(", ", IndustryGroups.bundled().labels()) + "."));
        return new MarketScope(Shipped.WORDS.place(where), Shipped.WORDS.branch(what));
    }

    // ── What has no effect here, and how it is said ─────────────

    /**
     * What a choice of dates cannot be narrowed to, each with the reason in plain words: a rate decision belongs to no line of
     * business, and of some indexes nobody knows the companies.
     */
    public Map<Part, String> gaps(MarketScope scope, CalendarSelection selection) {
        Map<Part, String> gaps = new EnumMap<>(Part.class);
        if (scope.place() != null) {
            Reach reach = reach(scope.place());
            if (reach.members().isEmpty() && reach.countries().isEmpty()) gaps.put(Part.PLACE, "Welche Firmen im Index " + scope.place().name() + " sind, ist nicht bekannt.");
        }
        if (scope.branch() != null && !general(selection).isEmpty()) gaps.put(Part.BRANCH, general(selection));
        return gaps;
    }

    /** Why these dates cannot be narrowed to a line of business, whatever it is: they belong to none; empty when they can. */
    public static String general(CalendarSelection selection) {
        return selection == CalendarSelection.ECONOMY || selection == CalendarSelection.EXPIRY ? selection.label() + " gelten für alle Branchen." : "";
    }

    /** What is left of a scope without the parts that have no effect. */
    public static MarketScope without(MarketScope scope, Map<Part, String> gaps) {
        return new MarketScope(gaps.containsKey(Part.PLACE) ? null : scope.place(), gaps.containsKey(Part.BRANCH) ? null : scope.branch());
    }

    /** Whether something the user holds or watches belongs to what is chosen; without that there is never a date of the own values to show. */
    public boolean owns(MarketScope scope, Collection<OwnValue> own) {
        return scope.everything() || own.stream().map(this::home).anyMatch(holds(scope));
    }

    /** What is chosen as part of a sentence: "aus Japan", "aus der Branche Halbleiter", "aus den USA und der Branche Autos"; empty for everything. */
    public static String from(MarketScope scope) {
        String place = scope.place() == null ? "" : from(scope.place());
        if (scope.branch() == null) return place;
        return (place.isEmpty() ? "aus " : place + " und ") + "der Branche " + scope.branch().name();
    }

    private static String from(Place place) {
        if (place.isIndex()) return "aus dem Index " + place.name();
        if (place.countries().size() == 1) {
            String code = place.countries().iterator().next();
            if (place.name().equals(Shipped.COUNTRIES.name(code))) return "aus " + Shipped.COUNTRIES.dative(code);
        }
        if (place.name().equals(EventCountries.EURO_AREA)) return "aus dem " + place.name();
        // "Naher Osten" and "Karibik" need an article nobody can guess from the name.
        return place.name().matches("(Nord- und )?[^ ]*(?i:europa|amerika|asien|afrika|skandinavien|pazifik)") ? "aus " + place.name() : "aus „" + place.name() + "“";
    }
}
