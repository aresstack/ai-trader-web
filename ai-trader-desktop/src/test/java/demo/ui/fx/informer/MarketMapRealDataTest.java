package demo.ui.fx.informer;

import com.aresstack.aitrader.analysis.research.indexes.BranchCourse;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.indexes.BranchBoard;
import com.aresstack.aitrader.application.indexes.BranchBoard.Shelf;
import com.aresstack.aitrader.application.indexes.BranchGuide;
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
        assertEquals(BranchGuide.bundled().all().stream().map(BranchGuide.Business::name).toList(), MAP.sectors(), "every line of business has a company, and there is no other");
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

    /**
     * Comdirect does not say where its sector indexes are at home. The overview used to tell from their companies, and of those in
     * "Dow Jones U.S. Food" too many have their seat abroad: food in the USA had 23 companies and no index (#636).
     */
    @Test void foodInTheUsaHasItsIndexAndItsCompanies() {
        MarketMap.Filter usa = MarketMap.Filter.ALL.withCountry("USA");
        Shelf food = BranchBoard.of(MAP, usa).shelf("Lebensmittel und Getränke").orElseThrow();
        assertEquals(List.of("Dow Jones U.S. Food"), names(food.own()));
        assertEquals(names(food.indexes()), names(MAP.indexes(usa.withSector("Lebensmittel und Getränke"))), "the list of the indexes says the same");
        assertTrue(food.companies().size() > 23, food.companies().size() + " companies");
        assertTrue(MEMBERS.get("XC0006882010").members().stream().filter(member -> member.isin().startsWith("US"))
                .allMatch(member -> food.companies().stream().anyMatch(company -> company.isin().equals(member.isin()))), "nobody in the index is missing");
        for (String called : List.of("Essen und Trinken", "Essen & Trinken")) {
            assertEquals(List.of("Dow Jones U.S. Food"), names(MAP.indexes(MarketMap.Filter.ALL.withText(called))), "whoever looks for it by comdirect's name finds it");
        }
    }

    /** What comdirect lists under a line of business, and three American indexes it lists under none: all of them can be found. */
    @Test void everySectorIndexStandsBelowItsLineOfBusinessAtItsHome() {
        assertTrue(MAP.indexes().stream().filter(entry -> !entry.index().sectors().isEmpty()).noneMatch(entry -> entry.sectors().isEmpty()));
        List<MarketMap.IndexEntry> sectors = MAP.indexes().stream().filter(entry -> !entry.sectors().isEmpty()).toList();
        assertEquals(40, sectors.size());
        for (MarketMap.IndexEntry entry : sectors) {
            MarketMap.Filter place = entry.countries().isEmpty() ? MarketMap.Filter.ALL.withRegion(entry.regions().getFirst()) : MarketMap.Filter.ALL.withCountry(entry.countries().getFirst());
            BranchBoard board = BranchBoard.of(MAP, place);
            for (String line : entry.sectors()) {
                assertTrue(names(board.shelf(line).orElseThrow().own()).contains(entry.index().name()), entry.name() + " is missing below " + line + " in " + board.home().name());
            }
        }
    }

    /** Nearly every line of business has something to be measured by: an official index, or enough companies whose prices are read. */
    @Test void linesOfBusinessAreMeasuredByIndexesOrByTheirCompanies() {
        String told = "and in the table of docs/oberflaeche/marktuebersicht.md";
        measured(MarketMap.Filter.ALL, "USA", 503, 13, 17, List.of(), told);
        measured(MarketMap.Filter.ALL.withCountry("USA"), "USA", 503, 13, 17, List.of(), told);
        measured(MarketMap.Filter.ALL.withCountry("Deutschland"), "Deutschland", 160, 15, 9, List.of("Dienstleister", "Internet", "Lebensmittel und Getränke", "Reisen und Freizeit"), told);
        measured(MarketMap.Filter.ALL.withRegion("Europa"), "Europa", 284, 6, 22, List.of("Biotech", "Elektronik und Geräte"), told);
        measured(MarketMap.Filter.ALL.withCountry("Frankreich"), "Europa", 284, 6, 22, List.of("Biotech", "Elektronik und Geräte"), "a country of Europe is measured by all of it");
        measured(MarketMap.Filter.ALL.withCountry("Japan"), "Japan", 225, 0, 28, List.of("Papier und Verpackung"), told);
        BranchBoard canada = BranchBoard.of(MAP, MarketMap.Filter.ALL.withCountry("Kanada"));
        assertEquals(228, canada.priced());
        assertEquals(159, canada.unknown(), "the window says that they are missing");
    }

    private static void measured(MarketMap.Filter place, String home, int priced, int byIndex, int byCompanies, List<String> without, String told) {
        BranchBoard board = BranchBoard.of(MAP, place);
        List<Shelf> computed = board.shelves().stream().filter(shelf -> shelf.own().isEmpty()).toList();
        assertEquals(home, board.home().name(), told);
        assertEquals(priced, board.priced(), home + ": companies " + told);
        assertEquals(0, board.unknown(), home + ": companies without a line of business");
        assertEquals(byIndex, board.shelves().size() - computed.size(), home + ": lines with an index " + told);
        assertEquals(byCompanies, computed.stream().filter(shelf -> shelf.kept().size() >= BranchCourse.MINIMUM).count(), home + ": lines computed from companies " + told);
        assertEquals(without, computed.stream().filter(shelf -> shelf.kept().size() < BranchCourse.MINIMUM).map(Shelf::name).toList(), home + ": lines without a number " + told);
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
