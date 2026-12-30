package com.aresstack.aitrader.domain;

import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What a list can be narrowed to: where and which line of business, each on its own and both together. */
class MarketScopeTest {
    private static final Place JAPAN = Place.country("jp", "Japan");
    private static final Place ASIA = Place.region("Asien", List.of("JP", "CN", "IN"));
    private static final Branch CHIPS = Branch.of(Sector.TECHNOLOGY, "Halbleiter");

    @Test void placeAndLineOfBusinessAreIndependentOfEachOther() {
        MarketScope both = MarketScope.ALL.withPlace(JAPAN).withBranch(CHIPS);
        assertEquals("Japan, Halbleiter", both.name());
        assertEquals("Halbleiter", both.withPlace(null).name());
        assertEquals("Japan", both.withBranch(null).name());
        assertEquals("", MarketScope.ALL.name());
        assertTrue(both.withPlace(null).withBranch(null).everything());
        assertTrue(both.has(Part.PLACE));
        assertFalse(both.withPlace(null).has(Part.PLACE));
    }

    @Test void aWindowGetsOnlyWhatItsListCanUse() {
        MarketScope both = new MarketScope(JAPAN, CHIPS);
        assertEquals(new MarketScope(JAPAN, null), both.only(Set.of(Part.PLACE)));
        assertEquals(new MarketScope(null, CHIPS), both.only(Set.of(Part.BRANCH)));
        assertEquals(MarketScope.ALL, both.only(Set.of()));
    }

    @Test void aPlaceHoldsItsCountries() {
        assertTrue(JAPAN.holds("JP"));
        assertTrue(JAPAN.holds("jp"), "a code counts however it is written");
        assertFalse(JAPAN.holds("CN"));
        assertFalse(JAPAN.holds(null));
        assertTrue(ASIA.holds("CN"));
        assertTrue(ASIA.concerns(List.of("US", "IN")));
        assertFalse(ASIA.concerns(List.of("US")));
        assertFalse(ASIA.concerns(List.of()), "nothing known about it is not enough");
        assertTrue(Place.index("XC0000000001", "Weltindex", List.of()).holds("US"), "without countries nothing is narrowed by them");
    }

    @Test void anIndexIsAPlaceOfItsOwn() {
        Place dax = Place.index("de0008469008", "DAX", List.of("DE"));
        assertTrue(dax.isIndex());
        assertEquals("DE0008469008", dax.index());
        assertFalse(JAPAN.isIndex());
        assertNotEquals(Place.country("DE", "Deutschland"), dax);
    }

    @Test void aSectorHoldsAllItsIndustriesAndAnIndustryOnlyItself() {
        Branch technology = Branch.of(Sector.TECHNOLOGY);
        assertEquals("Technologie", technology.name());
        assertTrue(technology.holds(Sector.TECHNOLOGY, "Software"));
        assertFalse(technology.holds(Sector.ENERGY, ""));
        assertTrue(CHIPS.holds(Sector.TECHNOLOGY, "halbleiter"));
        assertFalse(CHIPS.holds(Sector.TECHNOLOGY, "Software"));
        assertFalse(CHIPS.holds(Sector.TECHNOLOGY, null));
        assertEquals(technology, Branch.of(Sector.TECHNOLOGY, "Technologie"), "an industry with the sector's name is the sector");
    }

    @Test void severalIndustriesGoUnderOneWord() {
        Branch cars = new Branch("Autos", Sector.DISCRETIONARY, Set.of("Autohersteller", "Autozulieferer", "Autohandel"));
        assertEquals("Autos", cars.name());
        assertTrue(cars.holds(Sector.DISCRETIONARY, "Autozulieferer"));
        assertFalse(cars.holds(Sector.DISCRETIONARY, "Einzelhandel"));
        // One that reaches over several sectors belongs to none of them.
        Branch digital = new Branch("Digitales", null, Set.of("Software", "Internet"));
        assertTrue(digital.holds(Sector.TECHNOLOGY, "Software"));
        assertTrue(digital.holds(Sector.COMMUNICATION, "Internet"));
        assertFalse(digital.holds(null, null));
        assertThrows(IllegalArgumentException.class, () -> new Branch("Nichts", null, Set.of(" ")));
        assertThrows(IllegalArgumentException.class, () -> new Branch(" ", Sector.TECHNOLOGY, Set.of()));
    }

    @Test void aPlaceNeedsAName() {
        assertThrows(IllegalArgumentException.class, () -> Place.country("JP", " "));
        assertThrows(NullPointerException.class, () -> Place.country("JP", null));
    }
}
