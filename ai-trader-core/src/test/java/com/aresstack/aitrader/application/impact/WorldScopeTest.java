package com.aresstack.aitrader.application.impact;

import com.aresstack.aitrader.application.briefing.CompanyDirectory;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What a choice on the globe means to the other windows, and what theirs mean on the globe. */
class WorldScopeTest {
    private static final WorldCountries COUNTRIES = WorldCountries.bundled(HeadlinePlaces.bundled());
    private static final WorldScope SCOPE = new WorldScope(COUNTRIES);

    // ── Chosen on the globe ─────────────────────────────────────

    @Test void aCountryAndAPartOfTheWorldMeanTheSameElsewhere() {
        assertEquals(Place.country("JP", "Japan"), SCOPE.place(COUNTRIES.place("Japan")));
        Place euro = SCOPE.place(COUNTRIES.place("Euroraum"));
        assertEquals("Euroraum", euro.name());
        assertTrue(euro.holds("DE") && euro.holds("HR") && !euro.holds("GB"), euro.toString());
        Place strait = SCOPE.place(COUNTRIES.place("Straße von Hormus"));
        assertEquals(Set.of("IR", "OM", "AE"), strait.countries());
        assertEquals("Suezkanal", SCOPE.place(COUNTRIES.place("Suezkanal")).name());
        assertNull(SCOPE.place(COUNTRIES.place("")), "the whole world narrows nothing");
        assertNull(SCOPE.place((WorldCountries.Place) null));
    }

    @Test void anIndustryKeepsItsNamesAndFindsItsSector() {
        assertEquals(Branch.of(Sector.TECHNOLOGY, "Halbleiter"), SCOPE.branch(choice("Halbleiter")));
        assertEquals(new Branch("Autos", Sector.DISCRETIONARY, Set.of("Autohersteller", "Autozulieferer", "Autohandel")), SCOPE.branch(choice("Autos")));
        assertEquals(Branch.of(Sector.TECHNOLOGY), SCOPE.branch(IndustryChoice.of(Sector.TECHNOLOGY)));
        assertNull(SCOPE.branch(choice("Software und Internet")).sector(), "it reaches over two sectors");
        assertNull(SCOPE.branch(null));
    }

    // ── Chosen in another window ────────────────────────────────

    @Test void theGlobeTurnsToWhatAnotherWindowChose() {
        assertEquals(COUNTRIES.place("Japan"), SCOPE.place(Place.country("JP", "Japan")).orElseThrow());
        WorldCountries.Place asia = SCOPE.place(Place.region("Asien", MarketGeography.codes("Asien"))).orElseThrow();
        assertEquals("Asien", asia.label(), "the region as the other window names it");
        assertTrue(asia.codes().contains("AU"), "with the countries the other window counts to it");
        assertNotNull(SCOPE.place(Place.region("Straße von Hormus", Set.of("IR", "OM", "AE"))).orElseThrow().spot(), "a strait keeps its spot");
        assertNotNull(SCOPE.place(Place.region("Suezkanal", Set.of("EG"))).orElseThrow().spot());
    }

    @Test void anIndexIsTheCountryItStandsFor() {
        assertEquals(COUNTRIES.place("USA"), SCOPE.place(Place.index("US6488151084", "S&P 500", Set.of("US", "IE", "CH"))).orElseThrow(),
                "also when some of its companies have their seat elsewhere");
        assertEquals(COUNTRIES.place("Schweden"), SCOPE.place(Place.index("SE0000337842", "OMX Stockholm 30", Set.of("SE"))).orElseThrow());
        WorldCountries.Place stoxx = SCOPE.place(Place.index("EU0009658145", "EURO STOXX 50", Set.of("DE", "FR", "NL"))).orElseThrow();
        assertEquals("EURO STOXX 50", stoxx.label());
        assertEquals(Set.of("DE", "FR", "NL"), stoxx.codes());
        assertTrue(SCOPE.place(Place.index("GB00BJDQQQ59", "MSCI World", Set.of())).isEmpty(), "nobody can say where that is");
        assertTrue(SCOPE.place(Place.country("KY", "Kaimaninseln")).isEmpty(), "a place the globe does not have");
    }

    @Test void theIndustriesOfOtherWindowsAreKnownHere() {
        assertEquals(choice("Autos"), SCOPE.industry(SCOPE.branch(choice("Autos"))).orElseThrow());
        assertEquals(choice("Halbleiter"), SCOPE.industry(Branch.of(Sector.TECHNOLOGY, "Halbleiter")).orElseThrow());
        assertEquals(IndustryChoice.of(Sector.ENERGY), SCOPE.industry(Branch.of(Sector.ENERGY)).orElseThrow());
        assertEquals(IndustryChoice.ofIndustry("Autohersteller"), SCOPE.industry(Branch.of(Sector.DISCRETIONARY, "Autohersteller")).orElseThrow());
        assertTrue(SCOPE.industry(new Branch("Weltraumbergbau", Sector.INDUSTRIALS, Set.of("Weltraumbergbau"))).isEmpty());
        for (String industry : CompanyDirectory.bundled().industries()) {
            assertTrue(SCOPE.industry(new Branch(industry, null, Set.of(industry))).isPresent(), industry + " can be shown on the globe");
        }
    }

    private static IndustryChoice choice(String name) {
        return IndustryGroups.bundled().named(name).orElseThrow();
    }
}
