package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.application.world.WorldCountries.Place;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobePlacesTest {
    private static final WorldShapes WORLD = WorldShapes.load();
    private static final WorldCountries COUNTRIES = WorldCountries.bundled(HeadlinePlaces.bundled());
    private final GlobePlaces places = new GlobePlaces(WORLD, COUNTRIES);

    private Place found(String words) {
        return places.find(words).orElseThrow(() -> new AssertionError(words));
    }

    @Test void everyCountryOfTheGlobeIsFoundByItsNameAndItsKey() {
        for (WorldShapes.Country country : WORLD.countries()) {
            assertEquals(Set.of(country.key()), found(country.name()).codes(), country.name());
            assertEquals(Set.of(country.key()), found(country.key()).codes(), country.key());
        }
    }

    @Test void everyCountryOfAnAreaIsDrawn() {
        for (Place area : COUNTRIES.areas()) {
            for (String code : area.codes()) assertTrue(WORLD.byKey(code).isPresent(), area.label() + ": " + code);
        }
    }

    @Test void bothListsCallACountryTheSame() {
        List<String> different = WORLD.countries().stream().filter(country -> !country.code().isEmpty())
                .flatMap(country -> COUNTRIES.country(country.code()).stream())
                .filter(country -> !WORLD.byKey(country.code()).orElseThrow().name().equals(country.name()) && !WORLD.byKey(country.code()).orElseThrow().name().equals(country.brief()))
                .map(country -> country.name() + " / " + WORLD.byKey(country.code()).orElseThrow().name()).toList();
        assertEquals(List.of(), different);
    }

    @Test void severalPlacesBecomeOne() {
        Place three = found("Japan, Taiwan und Südkorea");
        assertEquals(Set.of("JP", "TW", "KR"), three.codes());
        assertEquals("Japan, Taiwan und Südkorea", three.label());
        assertTrue(found("Skandinavien und Finnland").codes().containsAll(Set.of("SE", "FI")));
        assertEquals(1, found("Trinidad und Tobago").codes().size(), "one country with an and in its name");
    }

    @Test void aBeginningIsEnoughWhenOnlyOneNameBeginsThatWay() {
        assertEquals(1, found("Antigua").codes().size());
        assertFalse(places.find("Atlantis").isPresent());
        assertFalse(places.find("Japan und Atlantis").isPresent(), "half of an answer would not be noticed");
    }
}
