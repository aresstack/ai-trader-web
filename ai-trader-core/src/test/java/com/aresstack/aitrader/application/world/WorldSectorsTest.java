package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.domain.MarketGeography;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldSectorsTest {
    private static final MarketGeography.Country DE = new MarketGeography.Country("DE", "Deutschland", MarketGeography.EUROPE);
    private static final MarketGeography.Country US = new MarketGeography.Country("US", "USA", MarketGeography.AMERICAS);

    private static MarketMap.Company company(String isin, MarketGeography.Country country, String... sectors) {
        return new MarketMap.Company(isin, isin, country, List.of(sectors), List.of());
    }

    private final WorldSectors world = WorldSectors.of(List.of(
            company("DE0001", DE, "Automobil"), company("DE0002", DE, "Automobil"), company("DE0003", DE, "Chemie"),
            company("DE0004", DE, "Chemie", "Automobil"),
            company("US0001", US, "Technologie"), company("US0002", US, "Technologie"), company("US0003", US, "Technologie"),
            company("US0004", US, "Technologie"), company("US0005", US, "Automobil"),
            company("XX0001", null, "Technologie"), company("DE0005", DE)));

    @Test
    void everyCountryHasItsSectorsWithTheStrongestFirst() {
        assertEquals(List.of(new WorldSectors.Part("Automobil", 3, 0.75), new WorldSectors.Part("Chemie", 2, 0.5)),
                world.of("DE"));
        assertEquals("Technologie", world.strongest("US").orElseThrow().sector());
        assertEquals(0.8, world.strongest("US").orElseThrow().share(), 1e-9);
        assertTrue(world.strongest("FR").isEmpty());
    }

    @Test
    void aCompanyWithoutCountryOrSectorIsNotPlacedAndOneSeenTwiceCountsOnce() {
        WorldSectors twice = WorldSectors.of(List.of(company("DE0001", DE, "Chemie"), company("DE0001", DE, "Chemie"),
                company("XX0001", null, "Chemie"), company("DE0002", DE)));

        assertEquals(1, twice.count("DE", "Chemie"));
        assertEquals(1, twice.companies().get("DE").intValue());
        assertEquals(List.of("DE"), twice.countries("Chemie"));
    }

    @Test
    void theSectorsOfTheWorldAreOrderedByTheirCompanies() {
        assertEquals(List.of("Automobil", "Technologie", "Chemie"), world.sectors());
    }

    @Test
    void aLayerShowsWhereASectorSitsAgainstTheCountryWithTheMost() {
        assertEquals(1.0, world.strength("DE", "Automobil"), 1e-9);
        assertEquals(1 / 3.0, world.strength("US", "Automobil"), 1e-9);
        assertEquals(0.0, world.strength("DE", "Technologie"), 1e-9);
        assertEquals(0.0, world.strength("DE", "Gibt es nicht"), 1e-9);
        assertEquals(List.of("DE", "US"), world.countries("Automobil"));
    }

    @Test
    void withoutCompaniesThereAreNoLayers() {
        assertTrue(WorldSectors.none().isEmpty());
        assertTrue(WorldSectors.of((MarketMap) null).isEmpty());
        assertTrue(WorldSectors.none().sectors().isEmpty());
    }
}
