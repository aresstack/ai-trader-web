package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketGeography;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketIndex.IndexFilter;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Branch;
import com.aresstack.aitrader.domain.MarketScope.Part;
import com.aresstack.aitrader.domain.MarketScope.Place;
import com.aresstack.aitrader.domain.research.sectors.Sector;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** What the choices of the market overview mean to other windows, and what theirs mean here. */
class OverviewScopeTest {
    private static final Instant AT = Instant.parse("2026-12-19T04:33:49Z");
    private static final MarketIndex DAX = index("DE0008469008", "DAX Performance-Index", region("Europa"), region("Deutschland"));
    private static final MarketIndex STOXX = index("EU0009658145", "EURO STOXX 50", region("Europa"));
    private static final MarketIndex NORDIC = index("FI0008900212", "OMX Helsinki 25", region("Europa"));
    private static final MarketIndex NIKKEI = index("JP9010C00002", "Nikkei225©", region("Asien"));
    private static final MarketIndex WORLD = index("GB00BJDQQQ59", "MSCI World", region("Welt"));
    private static final MarketIndex CHIPS = index("DE0007238248", "DAXsubsector Semiconductors", sector("Halbleiter"));
    private static final MarketIndex SOFTWARE = index("XC0006882515", "Dow Jones U.S. Software Index", sector("Software"));
    private static final MarketIndex CHEMICALS = index("DE0009660126", "DAXsector Chemicals", sector("Chemie"));
    private static final MarketIndex WATER = index("XC0000000001", "Wasser-Index", sector("Wasser"));

    private static final Map<String, IndexComposition> MEMBERS = Map.of(
            DAX.isin(), members(DAX, "DE000BASF111", "DE0006231004", "NL0000235190"),
            STOXX.isin(), members(STOXX, "DE000BASF111", "FR0000120271", "NL0010273215", "IT0003128367"),
            NIKKEI.isin(), members(NIKKEI, "JP3633400001", "JP3435000009", "JP3571400005"),
            CHIPS.isin(), members(CHIPS, "DE0006231004", "DE000A1K0235", "DE000WAF3001"),
            SOFTWARE.isin(), members(SOFTWARE, "US5949181045", "US68389X1054", "US79466L3024"),
            CHEMICALS.isin(), members(CHEMICALS, "DE000BASF111", "DE000EVNK013", "DE0005470405"));
    private static final MarketMap MARKET = MarketMap.of(
            new IndexCatalog(AT, "Comdirect", "", List.of(DAX, STOXX, NORDIC, NIKKEI, WORLD, CHIPS, SOFTWARE, CHEMICALS, WATER)),
            isin -> Optional.ofNullable(MEMBERS.get(isin)));
    private static final OverviewScope WORDS = new OverviewScope(MARKET);

    private static final Place JAPAN = Place.country("JP", "Japan");
    private static final Place EURO = Place.region("Euroraum", Set.of("DE", "FR", "IT", "ES", "NL", "BE", "AT", "IE", "PT", "GR", "FI", "LU"));

    // ── Chosen here ────────────────────────────────────────────

    @Test void aCountryARegionAndASectorMeanTheSameElsewhere() {
        assertEquals(new MarketScope(JAPAN, null), OverviewScope.of(Filter.ALL.withRegion("Asien").withCountry("Japan")));
        MarketScope chemicals = OverviewScope.of(Filter.ALL.withRegion("Asien").withSector("Chemie").withText("nikkei"));
        assertEquals("Asien", chemicals.place().name());
        assertTrue(chemicals.place().countries().containsAll(Set.of("JP", "CN", "KR", "AU")));
        assertFalse(chemicals.place().holds("US"));
        assertEquals(Branch.of(Sector.MATERIALS, "Chemie"), chemicals.branch());
        assertEquals(MarketScope.ALL, OverviewScope.of(Filter.ALL.withText("dax")));
    }

    @Test void whatIsNoPlaceStaysInTheOverview() {
        assertNull(OverviewScope.of(Filter.ALL.withRegion("Rohstoffe")).place());
        assertNull(OverviewScope.of(Filter.ALL.withRegion("Welt")).place());
        assertNull(OverviewScope.of(Filter.ALL.withSector("Wasser")).branch(), "a sector that has come up since");
    }

    @Test void aLineOfBusinessGoesToTheOtherWindowsAndComesBackAsTheSameChoice() {
        for (String name : MARKET.sectors()) {
            if (name.equals("Wasser")) continue;
            Branch branch = OverviewScope.of(Filter.ALL.withSector(name)).branch();
            assertNotNull(branch, name);
            assertEquals(name, branch.name());
            assertEquals(Filter.ALL.withSector(name), WORDS.show(Filter.ALL, branch));
        }
    }

    // ── Chosen in another window ───────────────────────────────

    @Test void aCountryIsShownWithinItsRegion() {
        assertEquals(Filter.ALL.withCountry("Japan"), WORDS.show(Filter.ALL, JAPAN));
        assertEquals(List.of("Nikkei225©"), names(WORDS.show(Filter.ALL, JAPAN)));
        assertEquals(Filter.ALL.withRegion("Asien").withCountry("Japan"), WORDS.show(Filter.ALL.withRegion("Asien"), JAPAN));
        assertEquals(Filter.ALL.withCountry("Japan"), WORDS.show(Filter.ALL.withRegion("Europa").withCountry("Deutschland"), JAPAN));
    }

    @Test void theRegionsOfTheOverviewAreFoundAgain() {
        Place asia = OverviewScope.of(Filter.ALL.withRegion("Asien")).place();
        assertEquals(Filter.ALL.withRegion("Asien"), WORDS.show(Filter.ALL.withCountry("Deutschland"), asia));
    }

    @Test void anAreaWithoutAWordOfItsOwnGoesByItsCountries() {
        Filter euro = WORDS.show(Filter.ALL.withRegion("Asien").withText("a"), EURO).withText(null);
        assertEquals(Optional.of(EURO), euro.area());
        assertNull(euro.region());
        // By its country, by its members; a region lying half in the area says too little about an index nobody has read.
        assertEquals(List.of("DAX Performance-Index", "EURO STOXX 50", "DAXsubsector Semiconductors", "DAXsector Chemicals"), names(euro));
        assertTrue(MARKET.companies(euro).stream().allMatch(company -> EURO.holds(company.country().code())));
        assertEquals(List.of("Deutschland", "Frankreich", "Italien", "Niederlande"), MARKET.countries(euro));
        assertEquals(EURO, OverviewScope.of(euro).place());
        // One country of it is one step away, and the area is there again afterwards.
        Filter germany = euro.withCountry("Deutschland");
        assertEquals(Place.country("DE", "Deutschland"), OverviewScope.of(germany).place());
        assertEquals(germany, WORDS.show(euro, Place.country("DE", "Deutschland")));
        assertEquals(EURO, OverviewScope.of(germany.withCountry(null)).place());
    }

    @Test void aRegionThatLiesInTheAreaCountsUntilTheMembersAreKnown() {
        Place europe = Place.region("Europa & Afrika", Set.of("DE", "FR", "GB", "IT", "AT", "CH", "NL", "ES", "IE", "BE", "GR", "NO", "FI", "SE", "PT", "DK", "PL", "ZA"));
        assertTrue(names(WORDS.show(Filter.ALL, europe)).contains("OMX Helsinki 25"));
        assertFalse(names(WORDS.show(Filter.ALL, europe)).contains("MSCI World"));
    }

    @Test void anIndexStandsForItsCompanies() {
        Place dax = MARKET.index(DAX.isin()).orElseThrow().place();
        assertEquals(Place.index(DAX.isin(), "DAX", Set.of("DE")), dax);
        Filter filter = WORDS.show(Filter.ALL.withCountry("Japan").withSector("Chemie"), dax);
        assertEquals(Optional.of(dax), filter.index());
        assertEquals(dax, OverviewScope.of(filter).place());
        // The list of indexes stays, with the index in it whatever sector is chosen besides; the companies are its own.
        assertEquals(List.of("DAX Performance-Index", "DAXsector Chemicals"), names(filter));
        assertEquals(List.of("DE000BASF111"), MARKET.companies(filter).stream().map(MarketMap.Company::isin).toList());
        assertEquals(3, MARKET.companies(filter.withSector(null)).size());
        assertEquals(List.of(DAX), MARKET.behindCompanies(filter).stream().map(MarketMap.IndexEntry::index).toList());
        assertEquals(List.of(), names(filter.withText("nikkei")), "what the user looks for goes first");
        assertEquals(Place.country("JP", "Japan"), OverviewScope.of(filter.withCountry("Japan")).place(), "a country takes its place");
    }

    @Test void theCountriesOfAnIndexComeFromItsCompaniesOrItsRegion() {
        assertEquals(Set.of("DE", "FR", "NL", "IT"), MARKET.index(STOXX.isin()).orElseThrow().place().countries());
        assertEquals(MarketGeography.codes("Europa"), MARKET.index(NORDIC.isin()).orElseThrow().place().countries());
        assertEquals(Set.of(), MARKET.index(WORLD.isin()).orElseThrow().place().countries());
    }

    @Test void aWholeSectorHasTheIndexesOfAllLinesOfBusinessInIt() {
        Filter technology = WORDS.show(Filter.ALL.withSector("Chemie"), Branch.of(Sector.TECHNOLOGY));
        assertEquals(Filter.ALL.withSector("Technologie"), technology);
        assertEquals(List.of("DAXsubsector Semiconductors", "Dow Jones U.S. Software Index"), names(technology));
        assertEquals(9, MARKET.companies(technology).size(), "three of them are only in the lists of whole markets");
        assertEquals(Branch.of(Sector.TECHNOLOGY), OverviewScope.of(technology).branch());
        assertEquals(Filter.ALL.withSector("Halbleiter"), WORDS.show(technology, Branch.of(Sector.TECHNOLOGY, "Halbleiter")));
        // One the overview has no name for stays what it is, and finds what belongs to it for the better part.
        Filter materials = WORDS.show(Filter.ALL, Branch.of(Sector.MATERIALS));
        assertNull(materials.sector());
        assertEquals(List.of("DAXsector Chemicals"), names(materials));
        assertEquals(Branch.of(Sector.MATERIALS), OverviewScope.of(materials).branch());
    }

    @Test void aListThatGoesByWholeSectorsKnowsThemAsWell() {
        MarketIndex technology = index("XX0000DEMOT1", "Demo Technologie", sector("Technologie"));
        MarketMap demo = MarketMap.of(new IndexCatalog(AT, "Demo", "", List.of(technology, CHEMICALS)), isin -> Optional.empty());
        Branch branch = OverviewScope.of(Filter.ALL.withSector("Technologie")).branch();
        assertEquals(Branch.of(Sector.TECHNOLOGY), branch);
        assertEquals(Map.of(), new OverviewScope(demo).gaps(new MarketScope(null, branch)));
        assertEquals(List.of(technology.name()), demo.indexes(new OverviewScope(demo).show(Filter.ALL, branch)).stream().map(entry -> entry.index().name()).toList());
    }

    @Test void severalIndustriesAreTheSectorsThatHaveThem() {
        Branch digital = new Branch("Digitales", null, Set.of("Software", "Halbleiter", "Pharma"));
        Filter filter = WORDS.show(Filter.ALL, digital);
        assertEquals(List.of("DAXsubsector Semiconductors", "Dow Jones U.S. Software Index"), names(filter));
        assertEquals(digital, OverviewScope.of(filter).branch(), "the word the user knows stays");
        assertEquals(8, MARKET.companies(filter).size(), "those of the two indexes, and a maker of chips each from the Netherlands and Japan");
    }

    /** Narrower than any line of business here: the indexes are those of the line it is in, the companies its own alone. */
    @Test void ofASingleIndustryOnlyItsOwnCompaniesAreLeft() {
        Branch devices = Branch.of(Sector.TECHNOLOGY, "Computer und Geräte");
        MarketIndex american = index("US6488151084", "S&P 500 INDEX,RTH", region("USA")), electronics = index("DE0007238230", "DAXsubsector Electronic Components", sector("Hardware"));
        MarketMap market = MarketMap.of(new IndexCatalog(AT, "Comdirect", "", List.of(american, electronics)),
                isin -> isin.equals(american.isin()) ? Optional.of(members(american, "US0378331005", "US5949181045")) : Optional.empty());
        Filter filter = new OverviewScope(market).show(Filter.ALL, devices);
        assertEquals(devices, filter.more().branch());
        assertEquals(List.of("US0378331005"), market.companies(filter).stream().map(MarketMap.Company::isin).toList());
        assertEquals(List.of(electronics), market.indexes(filter).stream().map(MarketMap.IndexEntry::index).toList());
    }

    @Test void placeAndSectorHoldTogether() {
        Filter filter = WORDS.show(WORDS.show(Filter.ALL, Place.country("DE", "Deutschland")), Branch.of(Sector.TECHNOLOGY));
        assertEquals(List.of("DAXsubsector Semiconductors"), names(filter));
        assertEquals(List.of("DAXsector Chemicals"), names(filter.withSector("Chemie")));
    }

    // ── Back to everything ─────────────────────────────────────

    @Test void takingTheFilterAwayTakesTheChoiceAway() {
        assertEquals(Filter.ALL, WORDS.show(Filter.ALL.withRegion("Asien").withCountry("Japan"), (Place) null));
        assertEquals(Filter.ALL.withSector("Chemie"), WORDS.show(WORDS.show(Filter.ALL.withSector("Chemie"), EURO), (Place) null));
        assertEquals(Filter.ALL.withCountry("Japan"), WORDS.show(Filter.ALL.withCountry("Japan").withSector("Chemie"), (Branch) null));
        assertEquals(Filter.ALL, WORDS.show(WORDS.show(Filter.ALL, Branch.of(Sector.TECHNOLOGY)), (Branch) null));
        // What the others never heard of stays.
        assertEquals(Filter.ALL.withRegion("Rohstoffe"), WORDS.show(Filter.ALL.withRegion("Rohstoffe"), (Place) null));
        assertEquals(Filter.ALL.withSector("Wasser"), WORDS.show(Filter.ALL.withSector("Wasser"), (Branch) null));
        assertEquals(Filter.ALL.withCountry("Japan"), WORDS.show(Filter.ALL.withRegion("Rohstoffe"), JAPAN));
    }

    @Test void whatTheOverviewDoesNotKnowLeavesEverythingInAndIsSaid() {
        Place kenya = Place.country("KE", "Kenia");
        Branch pharma = Branch.of(Sector.HEALTH, "Pharma");
        Place other = Place.index("XC0000000099", "Anderer Index", Set.of("DE"));
        assertEquals(Filter.ALL, WORDS.show(Filter.ALL.withCountry("Japan"), kenya));
        assertEquals(Filter.ALL, WORDS.show(Filter.ALL.withSector("Chemie"), pharma));
        assertEquals(Filter.ALL, WORDS.show(Filter.ALL, other));
        assertEquals(Map.of(Part.PLACE, "Für Kenia gibt es hier keine Indizes.", Part.BRANCH, "Die Marktübersicht führt Pharma nicht als eigene Branche."),
                WORDS.gaps(new MarketScope(kenya, pharma)));
        assertEquals(Map.of(Part.PLACE, "Diesen Index führt die Marktübersicht nicht."), WORDS.gaps(new MarketScope(other, null)));
        assertEquals(Map.of(), WORDS.gaps(new MarketScope(JAPAN, Branch.of(Sector.TECHNOLOGY))));
        assertEquals(Map.of(), new OverviewScope(MarketMap.empty()).gaps(new MarketScope(kenya, pharma)), "nobody knows before the list is there");
    }

    private static List<String> names(Filter filter) {
        return MARKET.indexes(filter).stream().map(entry -> entry.index().name()).toList();
    }

    private static MarketIndex index(String isin, String name, IndexFilter... filters) {
        return new MarketIndex(isin, name, "https://www.comdirect.de/inf/indizes/werte/" + isin, null, null, null, List.of(filters));
    }

    private static IndexFilter region(String label) {
        return new IndexFilter("region", label, label);
    }

    private static IndexFilter sector(String label) {
        return new IndexFilter("sector", label, label);
    }

    private static IndexComposition members(MarketIndex index, String... isins) {
        return new IndexComposition(index.isin(), index.name(), AT, IndexComposition.Status.COMPLETE, isins.length,
                Arrays.stream(isins).map(isin -> new IndexMember(isin, isin, null, null, null)).toList(), "Comdirect", null);
    }
}
