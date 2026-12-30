package com.aresstack.aitrader.domain;

import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.Collection;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What a window with a list is narrowed to: a place and a line of business. The two are independent of each other,
 * "Japan" and "Halbleiter" hold together; one that is missing leaves everything in. A window that shows one security
 * never goes by it.
 *
 * @param place  a country, a region or an index; null for the whole world
 * @param branch a sector or industries of it; null for all of them
 */
public record MarketScope(Place place, Branch branch) {
    /** The two sides of a scope; a window says which of them its list can be narrowed to. */
    public enum Part { PLACE, BRANCH }

    /** Nothing is narrowed. */
    public static final MarketScope ALL = new MarketScope(null, null);

    /**
     * Where. Every window understands the countries; the index is for those that know its members.
     *
     * @param name      as the user reads it: "Japan", "Asien-Pazifik", "DAX"
     * @param countries ISO codes: one for a country, several for a region, for an index those its companies come
     *                  from; empty where nobody can say, and then nothing is narrowed by country
     * @param index     ISIN of the index; empty for a country or a region
     */
    public record Place(String name, Set<String> countries, String index) {
        public Place {
            name = Objects.requireNonNull(name, "name").strip();
            if (name.isEmpty()) throw new IllegalArgumentException("Ein Ort braucht einen Namen.");
            countries = countries.stream().map(code -> code.strip().toUpperCase(Locale.ROOT)).filter(code -> !code.isEmpty())
                    .collect(Collectors.toUnmodifiableSet());
            index = index == null ? "" : index.strip().toUpperCase(Locale.ROOT);
        }

        public static Place country(String code, String name) {
            return new Place(name, Set.of(code), "");
        }

        public static Place region(String name, Collection<String> countries) {
            return new Place(name, Set.copyOf(countries), "");
        }

        /** @param countries where its companies come from; empty when that is not known */
        public static Place index(String isin, String name, Collection<String> countries) {
            return new Place(name, Set.copyOf(countries), isin);
        }

        public boolean isIndex() {
            return !index.isEmpty();
        }

        /** Whether the country belongs to it; true for every country while the place names none. */
        public boolean holds(String country) {
            return countries.isEmpty() || country != null && countries.contains(country.strip().toUpperCase(Locale.ROOT));
        }

        /** Whether something that concerns these countries concerns the place; nothing known about it is not enough. */
        public boolean concerns(Collection<String> codes) {
            return countries.isEmpty() || codes.stream().anyMatch(this::holds);
        }
    }

    /**
     * Which line of business: a whole sector, one industry of it, or several under a word everybody knows, such as
     * "Autos" for those who make them, supply parts and sell them.
     *
     * @param name       as the user reads it: "Technologie", "Halbleiter", "Autos"
     * @param sector     the sector it is or belongs to; null for one that reaches over several
     * @param industries its industries by the names the application uses everywhere, those of
     *                   {@code CompanyDirectory}; empty for the whole sector
     */
    public record Branch(String name, Sector sector, Set<String> industries) {
        public Branch {
            name = Objects.requireNonNull(name, "name").strip();
            if (name.isEmpty()) throw new IllegalArgumentException("Eine Branche braucht einen Namen.");
            industries = industries.stream().map(String::strip).filter(industry -> !industry.isEmpty()).collect(Collectors.toUnmodifiableSet());
            if (sector == null && industries.isEmpty()) throw new IllegalArgumentException(name + " braucht einen Sektor oder einzelne Branchen.");
        }

        public static Branch of(Sector sector) {
            return new Branch(sector.label(), sector, Set.of());
        }

        /** @param industry one industry of the sector; the whole sector without one, also when it only repeats its name */
        public static Branch of(Sector sector, String industry) {
            boolean whole = industry == null || industry.isBlank() || industry.strip().equalsIgnoreCase(sector.label());
            return whole ? of(sector) : new Branch(industry, sector, Set.of(industry));
        }

        /** Whether a company of this sector and industry belongs to it. */
        public boolean holds(Sector itsSector, String itsIndustry) {
            if (industries.isEmpty()) return sector == itsSector;
            return itsIndustry != null && industries.stream().anyMatch(itsIndustry.strip()::equalsIgnoreCase);
        }
    }

    /** Nothing is narrowed. */
    public boolean everything() {
        return place == null && branch == null;
    }

    public boolean has(Part part) {
        return (part == Part.PLACE ? place : branch) != null;
    }

    /** @param value null for the whole world */
    public MarketScope withPlace(Place value) {
        return new MarketScope(value, branch);
    }

    /** @param value null for all lines of business */
    public MarketScope withBranch(Branch value) {
        return new MarketScope(place, value);
    }

    /** What a window can use that narrows its list by these parts only. */
    public MarketScope only(Set<Part> parts) {
        return new MarketScope(parts.contains(Part.PLACE) ? place : null, parts.contains(Part.BRANCH) ? branch : null);
    }

    /** As the user reads it: "Japan", "Halbleiter" or "Japan, Halbleiter"; empty for everything. */
    public String name() {
        return Stream.of(place == null ? "" : place.name(), branch == null ? "" : branch.name())
                .filter(text -> !text.isEmpty()).collect(Collectors.joining(", "));
    }
}
