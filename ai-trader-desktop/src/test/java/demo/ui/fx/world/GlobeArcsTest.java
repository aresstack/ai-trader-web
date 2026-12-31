package demo.ui.fx.world;

import com.aresstack.aitrader.application.impact.ImpactRules.Exposure;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldCountries;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What of a company's business is drawn on the globe, and in which words. */
class GlobeArcsTest {
    private static final WorldCountries COUNTRIES = WorldCountries.bundled(HeadlinePlaces.bundled());
    private static final com.aresstack.aitrader.application.impact.Company SHARE =
            new com.aresstack.aitrader.application.impact.Company("XX0000DEMOA9", "Lumoptic Devices", List.of(), "US",
                    com.aresstack.aitrader.application.impact.Company.Market.US, 1);

    private static Exposure exposure(String country, Double percent, String what) {
        return new Exposure(SHARE.isin(), country, percent, what, "2025", null);
    }

    private static GlobeArcs.Company company(Exposure... exposures) {
        return GlobeArcs.Company.of(SHARE, List.of(exposures), COUNTRIES);
    }

    @Test void eachCountryGetsAnArcWithItsPart() {
        GlobeArcs.Company company = company(exposure("TW", 48.0, Exposure.SUPPLY), exposure("CN", 22.0, Exposure.SALES), exposure("JP", null, Exposure.SALES));
        assertEquals("Lumoptic Devices", company.name());
        assertEquals(List.of("Taiwan: Einkauf 48 %", "China 22 %", "Japan"), company.ways().stream().map(way -> way.text().replace('\u00a0', ' ')).toList());
        assertEquals(List.of(true, false, false), company.ways().stream().map(GlobeArcs.Way::bought).toList());
        assertEquals(List.of("US", "TW", "CN", "JP"), List.copyOf(company.countries()), "its home comes first, then the largest");
    }

    /** No arc leads from a country to itself. */
    @Test void whatItSellsAtHomeStandsBesideItsName() {
        GlobeArcs.Company company = company(exposure("US", 61.0, Exposure.SALES), exposure("CN", 22.0, Exposure.SALES));
        assertEquals("Lumoptic Devices · USA 61 %", company.name().replace('\u00a0', ' '));
        assertEquals(List.of("CN"), company.ways().stream().map(GlobeArcs.Way::country).toList());
    }

    @Test void nobodyFindsHisWayAmongDozensOfArcs() {
        List<Exposure> everywhere = new ArrayList<>();
        for (String code : List.of("CN", "JP", "KR", "TW", "DE", "FR", "GB", "IT", "ES", "NL", "SE", "BR", "MX", "CA")) everywhere.add(exposure(code, 6.0, Exposure.SALES));
        assertTrue(GlobeArcs.Company.of(SHARE, everywhere, COUNTRIES).ways().size() <= 10);
    }

    @Test void aCompanyNobodyHasReadAboutStandsAtItsHome() {
        GlobeArcs.Company company = company();
        assertEquals("US", company.home());
        assertTrue(company.ways().isEmpty());
    }
}
