package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.CompanyProfile;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.world.LeadIndex;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a share is looked at next to: its market's index, similar companies, and what it does. */
class SurroundingsTest {
    private static final List<LeadIndex> LEADS = List.of(new LeadIndex("FR", "CAC 40", "FR0003500008", ""));

    @Test void similarCompaniesComeFromTheSameIndustryTheOwnCountryFirst() {
        Surroundings around = Surroundings.of(Market.CHIP, Market.MAP, Market.DIRECTORY, LEADS);
        assertEquals("Halbleiter", around.industry());
        assertEquals("S&P 500", around.market().name());
        assertEquals(5, around.peers().size());
        assertEquals("Demo Halbleiter AG", around.peers().getLast().name(), "aus einem anderen Markt, also zuletzt");
        assertTrue(around.peers().stream().noneMatch(peer -> peer.isin().equals(Market.CHIP) || peer.isin().equals(Market.BANK)));
    }

    @Test void aShareInNoIndexIsComparedWithItsCountrysLeadIndex() {
        Surroundings around = Surroundings.of("FR0000000099", Market.MAP, Market.DIRECTORY, LEADS);
        assertEquals("CAC 40", around.market().name());
        assertEquals("", around.industry());
        assertTrue(around.peers().isEmpty());
        assertNull(Surroundings.of("JP0000000099", Market.MAP, Market.DIRECTORY, LEADS).market(), "nichts Passendes ist besser als etwas Geratenes");
        assertTrue(Surroundings.of("", MarketMap.empty(), CompanyDirectory.none(), List.of()).peers().isEmpty());
    }

    @Test void membersOfAnAmericanIndexAreAtHomeInNewYorkWhereverTheySit() {
        Instrument irish = Market.share(Market.IRISH_CHIP, "Emerald Devices");
        assertEquals(HomeMarket.US, Subject.of(irish, null, Market.MAP).home());
        assertEquals(HomeMarket.US, Subject.of(Market.share("US0000009999", "Unbekannt"), null, MarketMap.empty()).home());
        Instrument french = Market.share("FR0000000099", "Demo France");
        assertEquals(HomeMarket.GERMANY, Subject.of(french, Market.listing("FR0000000099", "ETR", "EUR"), Market.MAP).home());
        assertEquals(HomeMarket.US, Subject.of(french, Market.listing("FR0000000099", "NYSE", "USD"), Market.MAP).home());
        Instrument german = Market.share(Market.GERMAN_CAR, "Demo Auto AG");
        Subject atXetra = Subject.of(german, Market.listing(Market.GERMAN_CAR, "ETR", "EUR"), Market.MAP);
        assertTrue(atXetra.atHome());
        assertFalse(Subject.of(german, Market.listing(Market.GERMAN_CAR, "NYSE", "USD"), Market.MAP).atHome());
        assertEquals(Market.GERMAN_CAR, atXetra.key());
    }

    /** Not every collected American index is one of the large ones, and a new user has collected none yet. */
    @Test void theNameOfAnIndexOrTheVenueSaysWhereAShareIsAtHome() {
        assertEquals(HomeMarket.US, home("Demo-US-Index 60"));
        assertEquals(HomeMarket.US, home("Demo Jones U.S. Railroads"));
        assertEquals(HomeMarket.GERMANY, home("Demo World ex USA"));
        assertEquals(HomeMarket.GERMANY, home("Demo Moskau (US-Dollar)"));
        assertEquals(HomeMarket.GERMANY, home("Demo-Index 12"));
        Instrument demo = Market.share("XX0000000017", "Railbourne");
        assertEquals(HomeMarket.US, Subject.of(demo, Market.listing("XX0000000017", "NYSE", "USD"), MarketMap.empty()).home());
        assertEquals(HomeMarket.GERMANY, Subject.of(demo, Market.listing("XX0000000017", "ETR", "EUR"), null).home());
    }

    private static HomeMarket home(String index) {
        MarketIndex known = new MarketIndex("XX0000000099", index, "", null, null, null, List.of());
        MarketMap map = MarketMap.of(new IndexCatalog(Market.AT, "Demo", "", List.of(known)),
                isin -> Optional.of(Market.composition(isin, index, List.of(Market.member("XX0000000017", "Railbourne")))));
        return Subject.home("XX0000000017", map);
    }

    @Test void theOwnSentenceBeatsTheProvidersAndTheIndustryIsTheLastResort() {
        assertEquals("Entwickelt Chips für Rechenzentren.", CompanyPortrait.of(Market.DIRECTORY.of(Market.CHIP).orElseThrow(), profile("Etwas anderes.")));
        assertEquals("Die Demo AG baut u. a. Pumpen und Ventile für Wasserwerke.",
                CompanyPortrait.of(null, profile("Die Demo AG wurde 1902 gegründet. Die Demo AG baut u. a. Pumpen und Ventile für Wasserwerke. Sie ist groß.")));
        assertEquals("Firma aus der Branche Halbleiter.", CompanyPortrait.of(Market.DIRECTORY.of(Market.CHIP_B).orElseThrow(), profile("")));
        assertEquals("Firma aus der Branche Halbleiter.", CompanyPortrait.of(Market.DIRECTORY.of(Market.CHIP_B).orElseThrow(),
                profile("The company designs chips for the automotive industry and sells them to makers.")), "Englisch hilft dem Leser nicht");
        assertEquals("", CompanyPortrait.of(null, null));
        String long_ = "Die Demo AG entwickelt, baut und verkauft Pumpen, Ventile, Rohre, Dichtungen, Messgeräte, Steuerungen, Antriebe und Zubehör für Wasserwerke, "
                + "Kraftwerke, Raffinerien, Schiffe, Krankenhäuser, Schwimmbäder und private Haushalte in mehr als hundert Ländern.";
        String shortened = CompanyPortrait.of(null, profile(long_));
        assertTrue(shortened.length() <= 192, shortened);
        assertTrue(shortened.endsWith(".") || shortened.endsWith("…"), shortened);
    }

    private static CompanyProfile profile(String description) {
        return new CompanyProfile("Demo AG", description, "", "", "", Map.of());
    }
}
