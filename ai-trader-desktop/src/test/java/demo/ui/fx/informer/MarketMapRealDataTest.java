package demo.ui.fx.informer;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.MarketGeography;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The market map over the bundled data, which is a real Comdirect collection (catalog of
 * 2026-12-19 over 30 region and sector filters, one member snapshot per index), not a fixture.
 */
class MarketMapRealDataTest {
    private static final IndexSeed.Seed SEED = IndexSeed.read().orElseThrow();
    private static final Map<String, IndexComposition> MEMBERS = SEED.compositions().stream()
            .collect(Collectors.toMap(IndexComposition::indexIsin, Function.identity()));
    private static final MarketMap MAP = MarketMap.of(SEED.catalog(), isin -> Optional.ofNullable(MEMBERS.get(isin)));

    @Test void bundledCollectionIsTheRealCatalog() {
        assertEquals(128, SEED.catalog().indexes().size());
        assertEquals("Comdirect", SEED.catalog().source());
        assertEquals(30, SEED.catalog().indexes().stream().flatMap(index -> index.filters().stream())
                .map(filter -> filter.kind() + filter.label()).distinct().count(), "13 regions and 17 sectors");
        assertEquals(128, SEED.compositions().size());
        assertEquals(40, MEMBERS.get("DE0008469008").members().size(), "DAX");
        assertTrue(MEMBERS.get("DE0008469008").complete());
    }

    @Test void searchingDaxOrDeutschlandFindsTheGermanIndexes() {
        List<String> dax = names(MAP.indexes(MarketMap.Filter.ALL.withText("DAX")));
        assertTrue(dax.contains("DAX Performance-Index"), dax.toString());
        assertTrue(dax.contains("MDAX Performance-Index"), dax.toString());
        List<String> germany = names(MAP.indexes(MarketMap.Filter.ALL.withText("Deutschland")));
        assertTrue(germany.containsAll(List.of("DAX Performance-Index", "TecDAX", "SDAX Performance-Index", "CDAX")), germany.toString());
        // Sector indexes carry no region at Comdirect; where they are at home the guide says, however few members they have.
        assertTrue(germany.containsAll(List.of("DAXsector Chemicals Performance-I..", "DAXsubsector Real Estate Performa..")), germany.toString());
        assertEquals(germany, names(MAP.indexes(MarketMap.Filter.ALL.withCountry("Deutschland"))));
    }

    /** Whoever picks a country finds everything the list shows below its heading, and every index has a name people know. */
    @Test void everyIndexStandsInTheGuideAndIsFoundByThePlaceOfItsHeading() {
        IndexGuide guide = IndexGuide.bundled();
        for (MarketMap.IndexEntry entry : MAP.indexes()) {
            IndexGuide.About about = guide.about(entry.index().isin()).orElseThrow(() -> new AssertionError(entry.index() + " has no line in index-guide.tsv"));
            // Below "Europa" and the like stands also what comdirect lists under a neighbouring region.
            about.heading().home().filter(home -> about.heading().sectors() || MarketGeography.countryNamed(home).isPresent())
                    .ifPresent(home -> assertTrue(entry.countries().contains(home) || entry.regions().contains(home),
                            about.name() + " stands below " + about.heading().label() + " but is at home in " + entry.regions() + entry.countries()));
        }
    }

    @Test void regionCountryAndSectorChoicesComeFromTheData() {
        assertTrue(MAP.regions().containsAll(List.of("Europa", "Osteuropa", "Nord- und Südamerika", "Asien", "Welt", "Rohstoffe")),
                MAP.regions().toString());
        assertTrue(MAP.countries("Europa").containsAll(List.of("Deutschland", "Frankreich", "Großbritannien", "Italien", "Österreich", "Schweiz")));
        assertFalse(MAP.countries("Europa").contains("USA"));
        assertEquals(17, MAP.sectors().size(), MAP.sectors().toString());
    }

    @Test void europeanChemicalCompanies() {
        MarketMap.Filter filter = MarketMap.Filter.ALL.withRegion("Europa").withSector("Chemie");
        List<String> indexes = names(MAP.indexes(filter));
        assertTrue(indexes.contains("DAXsector Chemicals Performance-I.."), indexes.toString());
        List<MarketMap.Company> companies = MAP.companies(filter);
        assertTrue(companies.stream().anyMatch(company -> company.isin().equals("DE000BASF111")), "BASF");
        assertTrue(companies.stream().allMatch(company -> company.sectors().contains("Chemie")));
        assertTrue(companies.stream().allMatch(company -> company.country() != null && company.country().region().equals("Europa")));
        assertTrue(MAP.companies(MarketMap.Filter.ALL.withCountry("USA").withSector("Chemie")).stream()
                .noneMatch(company -> company.isin().startsWith("DE")));
    }

    @Test void sectorAndRegionOverviewsAreFilled() {
        List<MarketMap.Group> sectors = MAP.bySector(MarketMap.Filter.ALL.withRegion("Europa"));
        assertTrue(sectors.size() >= 10, sectors.stream().map(MarketMap.Group::name).toList().toString());
        MarketMap.RegionGroup europe = MAP.byRegion(MarketMap.Filter.ALL).stream().filter(group -> group.name().equals("Europa"))
                .findFirst().orElseThrow();
        MarketMap.Group germany = europe.countries().stream().filter(group -> group.name().equals("Deutschland")).findFirst().orElseThrow();
        assertTrue(germany.indexes().size() >= 19);
        assertTrue(germany.companies().size() > 300, String.valueOf(germany.companies().size()));
        System.out.printf("Real data: %d indexes, %d companies, %d sectors, %d regions; Europa/Chemie: %d companies%n",
                MAP.indexes().size(), MAP.companies().size(), MAP.sectors().size(), MAP.regions().size(),
                MAP.companies(MarketMap.Filter.ALL.withRegion("Europa").withSector("Chemie")).size());
    }

    @Test void seedIsInstalledOnceAndNeverOverwrites(@TempDir Path home) {
        IndexDataStore store = new JsonIndexDataStore(home);
        assertTrue(IndexSeed.installIfEmpty(store));
        assertEquals(128, store.loadCatalog().orElseThrow().indexes().size());
        assertEquals(40, store.latestComposition("DE0008469008").orElseThrow().members().size());
        assertFalse(IndexSeed.installIfEmpty(store), "existing data stays");
        assertEquals(1, store.compositionHistory("DE0008469008").size());
    }

    private static List<String> names(List<MarketMap.IndexEntry> entries) {
        return entries.stream().map(entry -> entry.index().name()).toList();
    }
}
