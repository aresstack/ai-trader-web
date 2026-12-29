package com.aresstack.aitrader.application.world;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HeadlinePlacesTest {
    private final HeadlinePlaces places = HeadlinePlaces.bundled();

    @Test
    void findsACountryByNamePeopleCapitalAndCentralBank() {
        assertEquals(Set.of("JP"), places.countries("Bank of Japan holds rates"));
        assertEquals(Set.of("DE"), places.countries("Deutsche Exporte brechen ein"));
        assertEquals(Set.of("US"), places.countries("Federal Reserve Board announces approval of application"));
        assertEquals(Set.of("CN"), places.countries("Peking kündigt Konjunkturpaket an"));
    }

    @Test
    void aNameCountsWithItsGenitive() {
        assertEquals(Set.of("JP"), places.countries("Japans Notenbank lässt Leitzins unverändert"));
        assertEquals(Set.of("CN"), places.countries("China's exports rise"));
        assertEquals(Set.of("CU"), places.countries("Nach US-Angriff auf Kuba: UN-Sicherheitsrat tagt").stream()
                .filter(code -> code.equals("CU")).collect(java.util.stream.Collectors.toSet()));
        assertEquals(Set.of(), places.countries("Tell uss what you think"));
    }

    @Test
    void aHeadlineCanBelongToSeveralCountries() {
        assertEquals(Set.of("US", "CN"), places.countries("USA und China einigen sich auf Zollpause"));
    }

    @Test
    void theEuroAreaIsSpreadOverItsMembers() {
        Set<String> found = places.countries("ECB publishes supervisory banking statistics");

        assertTrue(found.containsAll(Set.of("DE", "FR", "IT", "ES")), found.toString());
        assertTrue(!found.contains(HeadlinePlaces.EURO_AREA));
    }

    @Test
    void shortAbbreviationsCountOnlyInTheirOwnCase() {
        assertEquals(Set.of("US"), places.countries("US stocks slip"));
        assertEquals(Set.of(), places.countries("Tell us what you think"));
        assertEquals(Set.of("US"), places.countries("Fed signals patience"));
        assertEquals(Set.of(), places.countries("Investors fed up with delays"));
    }

    @Test
    void aNameInsideAnotherWordDoesNotCount() {
        assertEquals(Set.of(), places.countries("Airbus liefert mehr Jets aus"));
        assertEquals(Set.of(), places.countries("Miranda takes over as chief executive"));
        assertEquals(Set.of("NG"), places.countries("Nigeria raises fuel prices"));
    }

    @Test
    void northAndSouthKoreaAreToldApart() {
        assertEquals(Set.of("KP"), places.countries("Nordkorea testet Rakete"));
        assertEquals(Set.of("KR"), places.countries("South Korean exports rise"));
    }

    @Test
    void aHeadlineWithoutAPlaceIsNotPlaced() {
        assertEquals(Set.of(), places.countries("Quarterly figures beat expectations"));
        assertEquals(Set.of(), places.countries(null));
    }

    @Test
    void theListCanBeExtendedWithoutCode() {
        HeadlinePlaces own = new HeadlinePlaces(List.of("# Kommentar", "XX\tAtlantis|atlantisch*|=AT"));

        assertEquals(Set.of("XX"), own.countries("Atlantische Werften melden Rekord"));
        assertEquals(Set.of(), own.countries("Look at this"));
    }
}
