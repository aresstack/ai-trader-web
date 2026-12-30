package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.world.WorldCountries.Place;
import com.aresstack.aitrader.domain.world.MarketRegion;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldCountriesTest {
    private final WorldCountries countries = WorldCountries.bundled(HeadlinePlaces.bundled());

    @Test void aCountryIsFoundByItsNameItsCodeAndByWhatHeadlinesCallIt() {
        for (String words : List.of("Japan", "japan", "JP", "jp")) assertEquals(Set.of("JP"), countries.place(words).codes(), words);
        assertEquals("Vereinigte Staaten", countries.place("USA").label());
        assertEquals(Set.of("GB"), countries.place("Großbritannien").codes());
        assertEquals("Chile", countries.place("Chile").label());
        assertEquals("im Irak", countries.inside("IQ"));
        assertEquals("in der Mongolei", countries.inside("MN"));
        assertFalse(countries.place("Atlantis").known());
        assertTrue(countries.place("").everywhere());
        assertTrue(countries.place("Welt").everywhere());
    }

    @Test void aPartOfTheWorldIsAllItsCountries() {
        Place south = countries.place("Südostasien");
        assertEquals("Südostasien", south.label());
        assertTrue(south.codes().containsAll(Set.of("ID", "TH", "VN", "SG")), south.codes().toString());
        assertFalse(south.codes().contains("CN"));
        assertNull(south.spot());
        assertEquals(countries.place("Naher Osten"), countries.place("nahost"));
        // The three sessions of the globe keep their own names, and "Amerika" stays the session of both Americas.
        assertEquals(MarketRegion.ASIA_PACIFIC.label(), countries.place("Asien-Pazifik").label());
        assertTrue(countries.place("Amerika").codes().containsAll(Set.of("US", "BR")));
        assertFalse(countries.place("Asien").codes().contains("AU"), "Australia belongs to the session, not to Asia");
    }

    @Test void aSeaRouteIsASpotWithTheCountriesBesideIt() {
        Place strait = countries.place("Straße von Hormus");
        assertNotNull(strait.spot());
        assertEquals(26.6, strait.spot().latitude(), 0.1);
        assertTrue(strait.codes().contains("IR"));
        assertEquals(strait, countries.place("Hormus"));
        assertEquals("Suezkanal", countries.place("suez").label());
    }

    @Test void everyCountryOfAnAreaHasAName() {
        // These two have no code of their own; the globe knows them by their names.
        Set<String> named = Set.of("Kosovo", "Somaliland");
        for (Place area : countries.areas()) {
            for (String code : area.codes()) assertTrue(named.contains(code) || countries.country(code).isPresent(), area.label() + ": " + code);
        }
        assertEquals(countries.areas().size(), new HashSet<>(countries.areas().stream().map(Place::label).toList()).size(), "no area twice");
    }

    @Test void theEuropeanUnionHas27MembersAndTheEuroArea21() {
        Set<String> union = countries.place("EU-Länder").codes();
        assertEquals(27, union.size());
        assertEquals(21, HeadlinePlaces.euroMembers().size());
        assertTrue(union.containsAll(HeadlinePlaces.euroMembers()));
        assertTrue(HeadlinePlaces.euroMembers().contains("BG"), "Bulgaria since 1 January 2026");
        assertEquals("Euroraum", countries.name(HeadlinePlaces.EURO_AREA));
    }

    @Test void theMembersOfTheEuroAreaAreGatheredOnlyWhenAllOfThemAreThere() {
        Set<String> all = HeadlinePlaces.spread(List.of(HeadlinePlaces.EURO_AREA, "US"));
        assertEquals(22, all.size());
        assertEquals(Set.of(HeadlinePlaces.EURO_AREA, "US"), HeadlinePlaces.gather(all));
        assertEquals(Set.of("DE", "FR"), HeadlinePlaces.gather(List.of("DE", "FR")));
    }
}
