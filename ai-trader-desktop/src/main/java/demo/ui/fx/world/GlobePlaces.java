package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.application.world.WorldCountries.Place;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * What a place given in words is on the globe: every country it draws, also those the world tools do not know, and every
 * part of the world and strait they do. Several places become one.
 */
final class GlobePlaces {
    private static final String APART = "\\s*[,;+]\\s*|\\s+und\\s+";
    /** So many letters at least say which country is meant when they are not its whole name. */
    private static final int BEGINNING = 4;

    private final WorldShapes shapes;
    private final WorldCountries countries;

    GlobePlaces(WorldShapes shapes, WorldCountries countries) {
        this.shapes = shapes;
        this.countries = countries;
    }

    /** Empty when no place is meant, or when only some of several are known: half of an answer would not be noticed. */
    Optional<Place> find(String words) {
        String asked = words == null ? "" : words.strip();
        // "Trinidad und Tobago" is one name, "Japan und Taiwan" are two.
        Optional<Place> named = named(asked);
        if (named.isPresent()) return named;
        Optional<Place> whole = one(asked);
        String[] parts = asked.split(APART);
        if (parts.length < 2 || whole.filter(place -> place.label().equalsIgnoreCase(asked)).isPresent()) return whole;
        List<Optional<Place>> found = Arrays.stream(parts).map(this::one).toList();
        if (found.stream().allMatch(Optional::isEmpty)) return whole;
        if (found.stream().anyMatch(Optional::isEmpty)) return Optional.empty();
        Set<String> codes = new LinkedHashSet<>();
        List<String> names = new ArrayList<>();
        for (Optional<Place> place : found) {
            codes.addAll(place.get().codes());
            names.add(place.get().label());
        }
        String last = names.remove(names.size() - 1);
        return Optional.of(new Place(String.join(", ", names) + " und " + last, codes, true));
    }

    /** A country by the very name or key the globe has for it. */
    private Optional<Place> named(String words) {
        return shapes.countries().stream().filter(country -> country.name().equalsIgnoreCase(words) || country.key().equalsIgnoreCase(words))
                .findFirst().map(GlobePlaces::place);
    }

    private Optional<Place> one(String words) {
        Optional<Place> named = named(words);
        if (named.isPresent()) return named;
        Place known = countries.place(words);
        if (known.known()) return Optional.of(known);
        // "Antigua" for "Antigua und Barbuda", as long as only one name begins that way.
        String beginning = words.strip().toLowerCase(Locale.ROOT);
        if (beginning.length() < BEGINNING) return Optional.empty();
        List<WorldShapes.Country> found = shapes.countries().stream().filter(country -> country.name().toLowerCase(Locale.ROOT).startsWith(beginning)).toList();
        return found.size() == 1 ? Optional.of(place(found.get(0))) : Optional.empty();
    }

    private static Place place(WorldShapes.Country country) {
        return new Place(country.name(), Set.of(country.key()), true);
    }
}
