package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketIndex.IndexFilter;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/** Combinable filters over indexes, sectors, regions and companies; shaped like the real Comdirect catalog. */
class MarketMapTest {
    private static final Instant AT = Instant.parse("2026-12-19T04:33:49Z");
    // Comdirect lists the DAX under region "Europa" and "Deutschland"; sector indexes carry no region.
    private static final MarketIndex DAX = index("DE0008469008", "DAX Performance-Index", region("eu", "Europa"), region("de", "Deutschland"));
    private static final MarketIndex STOXX = index("EU0009658145", "EURO STOXX 50", region("eu", "Europa"));
    // The ISINs are none the guide to the indexes knows, so only the members tell where they are at home.
    private static final MarketIndex CHEM_DE = index("DE000DEMOCH1", "DAXsector Chemicals", sector("chem", "Chemie"));
    private static final MarketIndex CHEM_US = index("XC000DEMOCH2", "Dow Jones U.S. Chemicals Index", sector("chem", "Chemie"));
    private static final MarketIndex SP500 = index("US6488151084", "S&P 500", region("us", "USA"));
    private static final MarketIndex WORLD = index("GB00BJDQQQ59", "MSCI World", region("w", "Welt"));

    private static final IndexMember BASF = new IndexMember("DE000BASF111", "BASF", null, null, null);
    private static final IndexMember SAP = new IndexMember("DE0007164600", "SAP", null, null, null);
    private static final IndexMember SIEMENS = new IndexMember("DE0007236101", "Siemens", null, null, null);
    private static final IndexMember TOTAL = new IndexMember("FR0000120271", "TotalEnergies", null, null, null);
    private static final IndexMember DOW = new IndexMember("US2605571031", "Dow Inc.", null, null, null);
    private static final IndexMember APPLE = new IndexMember("US0378331005", "Apple", null, null, null);
    private static final IndexMember LINDE = new IndexMember("IE000S9YS762", "Linde", null, null, null);

    private static final Map<String, IndexComposition> MEMBERS = Map.of(DAX.isin(), composition(DAX, BASF, SAP, SIEMENS),
            STOXX.isin(), composition(STOXX, BASF, SAP, TOTAL),
            CHEM_DE.isin(), composition(CHEM_DE, BASF, BASF, SIEMENS),
            CHEM_US.isin(), composition(CHEM_US, DOW, DOW, DOW, LINDE),
            SP500.isin(), composition(SP500, APPLE, DOW));
    private final MarketMap map = MarketMap.of(new IndexCatalog(AT, "Comdirect", "", List.of(DAX, STOXX, CHEM_DE, CHEM_US, SP500, WORLD)),
            isin -> Optional.ofNullable(MEMBERS.get(isin)));

    @Test void countryLabelsBecomeCountriesInTheirRegion() {
        MarketMap.IndexEntry dax = map.index(DAX.isin()).orElseThrow();
        assertEquals(List.of("Europa"), dax.regions());
        assertEquals(List.of("Deutschland"), dax.countries());
        assertFalse(dax.geographyDerived());
        MarketMap.IndexEntry sp = map.index(SP500.isin()).orElseThrow();
        assertEquals(List.of("Nord- und Südamerika"), sp.regions());
        assertEquals(List.of("USA"), sp.countries());
    }

    @Test void sectorIndexesGetTheirCountryFromTheMembers() {
        MarketMap.IndexEntry chemDe = map.index(CHEM_DE.isin()).orElseThrow();
        assertEquals(List.of("Deutschland"), chemDe.countries());
        assertTrue(chemDe.geographyDerived());
        // 3 of 4 US members is below the 80 % share, so the US chemicals index stays without a country.
        assertEquals(List.of(), map.index(CHEM_US.isin()).orElseThrow().countries());
    }

    /** Before anybody has read its members, and whatever these say. */
    @Test void theGuideSaysWhereAnIndexOfOneLineOfBusinessIsAtHome() {
        MarketIndex estates = index("DE0007203812", "DAXsubsector Real Estate Performa..", sector("re", "Immobilien")), chemistry = index("XC0006881087", "Dow Jones U.S. Chemicals Index", sector("chem", "Chemie"));
        MarketMap known = MarketMap.of(new IndexCatalog(AT, "Comdirect", "", List.of(estates, chemistry)),
                isin -> isin.equals(chemistry.isin()) ? Optional.of(composition(chemistry, DOW, DOW, DOW, LINDE)) : Optional.empty());
        assertEquals(List.of(estates.isin()), known.indexes(MarketMap.Filter.ALL.withCountry("Deutschland")).stream().map(entry -> entry.index().isin()).toList());
        assertEquals(List.of("Nord- und Südamerika"), known.index(chemistry.isin()).orElseThrow().regions());
        assertEquals(List.of("USA"), known.index(chemistry.isin()).orElseThrow().countries());
        assertEquals(List.of(), known.unplaced(), "nothing left to read their members for");
    }

    @Test void searchingForACountryFindsItsIndexes() {
        List<String> names = map.indexes(MarketMap.Filter.ALL.withText("deutschland")).stream().map(entry -> entry.index().name()).toList();
        assertEquals(List.of("DAX Performance-Index", "DAXsector Chemicals"), names);
        assertEquals(List.of("DAX Performance-Index"), map.indexes(MarketMap.Filter.ALL.withText("DAX perf")).stream()
                .map(entry -> entry.index().name()).toList());
    }

    @Test void regionCountryAndSectorCombine() {
        MarketMap.Filter europeChemicals = MarketMap.Filter.ALL.withRegion("Europa").withSector("Chemie");
        assertEquals(List.of("DAXsector Chemicals"), map.indexes(europeChemicals).stream().map(entry -> entry.index().name()).toList());
        // Companies: line of business from their own industry, region from the ISIN country. Linde is Irish: Europe by seat.
        // Siemens makes no chemicals, whatever index it is a member of.
        assertEquals(List.of("BASF", "Linde"), map.companies(europeChemicals).stream().map(MarketMap.Company::name).toList());
        assertEquals(List.of("Dow Inc."), map.companies(MarketMap.Filter.ALL.withCountry("USA").withSector("Chemie")).stream()
                .map(MarketMap.Company::name).toList());
        assertEquals(List.of("TotalEnergies"), map.companies(MarketMap.Filter.ALL.withCountry("Frankreich")).stream()
                .map(MarketMap.Company::name).toList());
    }

    @Test void aCompanyIsInTheLinesOfBusinessOfItsOwnIndustry() {
        MarketMap.Company apple = map.companies(MarketMap.Filter.ALL.withText("apple")).getFirst();
        assertEquals(List.of("Elektronik und Geräte", "Technologie"), apple.sectors());
        assertEquals("USA", apple.countryName());
        MarketMap.Company basf = map.companies(MarketMap.Filter.ALL.withText("DE000BASF111")).getFirst();
        assertEquals(List.of("Chemie"), basf.sectors());
        assertEquals(3, basf.indexes().size());
    }

    /** Nobody has written down what these do: the index of one line of business says it, any other index does not. */
    @Test void aCompanyNobodyKnowsHasNoGuessedLineOfBusiness() {
        IndexMember builder = new IndexMember("XX0000000021", "Unbekannter Bau", null, null, null), other = new IndexMember("XX0000000022", "Ganz unbekannt", null, null, null);
        MarketIndex builders = index("CH0009097384", "STOXX Europe 600 Construction", sector("com", "Kommunikation"));
        MarketMap known = MarketMap.of(new IndexCatalog(AT, "Comdirect", "", List.of(builders, DAX)),
                isin -> Optional.of(isin.equals(builders.isin()) ? composition(builders, builder) : composition(DAX, builder, other)));
        assertEquals(List.of("Bau und Baustoffe"), known.index(builders.isin()).orElseThrow().sectors(), "comdirect lists it under communication");
        assertEquals(List.of("Bau und Baustoffe"), known.company(builder.isin()).orElseThrow().sectors());
        assertEquals(List.of(), known.company(other.isin()).orElseThrow().sectors());
    }

    /** What the program knows for itself, such as the invented companies of the demo mode, counts as well. */
    @Test void theOwnListOfIndustriesCanBeWiderThanTheShippedOne() {
        IndexMember invented = new IndexMember("XX0000000031", "Demo Schokolade", null, null, null);
        MarketMap known = MarketMap.of(new IndexCatalog(AT, "Demo", "", List.of(DAX)), isin -> Optional.of(composition(DAX, invented)),
                isin -> Optional.of(new Classified(isin, "", Sector.STAPLES, "Nahrungsmittel")));
        assertEquals(List.of("Lebensmittel und Getränke"), known.sectors());
        assertEquals(List.of(invented.isin()), known.companies(MarketMap.Filter.ALL.withSector("Lebensmittel und Getränke")).stream().map(MarketMap.Company::isin).toList());
    }

    @Test void anIndexIsFoundByAnyWordForItsLineOfBusiness() {
        MarketIndex food = index("XC0006882010", "Dow Jones U.S. Food Index", sector("food", "Essen & Trinken"));
        MarketMap known = MarketMap.of(new IndexCatalog(AT, "Comdirect", "", List.of(food, DAX)), isin -> Optional.empty());
        for (String word : List.of("Essen", "getränke", "nahrung", "Lebensmittel USA")) {
            assertEquals(List.of(food), known.indexes(MarketMap.Filter.ALL.withText(word)).stream().map(MarketMap.IndexEntry::index).toList(), word);
        }
    }

    @Test void choicesComeFromTheData() {
        assertEquals(List.of("Europa", "Nord- und Südamerika", "Welt"), map.regions());
        assertEquals(List.of("Deutschland", "Frankreich", "Irland"), map.countries("Europa"));
        assertEquals(List.of("Chemie", "Elektronik und Geräte", "Elektrotechnik", "Industrie", "Öl und Gas", "Software", "Technologie"), map.sectors());
    }

    @Test void indexesWithoutMembersAreReported() {
        assertEquals(List.of("MSCI World"), map.withoutMembers(MarketMap.Filter.ALL).stream().map(entry -> entry.index().name()).toList());
        assertTrue(map.withoutMembers(MarketMap.Filter.ALL.withRegion("Europa")).isEmpty());
    }

    private static MarketIndex index(String isin, String name, IndexFilter... filters) {
        return new MarketIndex(isin, name, "https://www.comdirect.de/inf/indizes/werte/" + isin, null, null, null, List.of(filters));
    }

    private static IndexFilter region(String value, String label) {
        return new IndexFilter("region", value, label);
    }

    private static IndexFilter sector(String value, String label) {
        return new IndexFilter("sector", value, label);
    }

    private static IndexComposition composition(MarketIndex index, IndexMember... members) {
        return new IndexComposition(index.isin(), index.name(), AT, IndexComposition.Status.COMPLETE, members.length,
                List.of(members), "Comdirect", null);
    }
}
