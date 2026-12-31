package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.application.indexes.BranchBoard.Home;
import com.aresstack.aitrader.application.indexes.BranchBoard.Shelf;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketIndex.IndexFilter;
import com.aresstack.aitrader.domain.MarketScope.Place;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which indexes and which companies stand for a line of business at one place, never those of another. */
class BranchBoardTest {
    private static final Instant AT = Instant.parse("2026-12-30T08:00:00Z");
    // Names as comdirect writes them: the big indexes are found by them.
    private static final MarketIndex SP500 = index("US6488151084", "S&P 500 INDEX,RTH", "USA"), DAX = index("DE0008469008", "DAX Performance-Index", "Deutschland"),
            EURO = index("EU0009658145", "EURO STOXX 50 Index (Kurs) (EUR)", "Europa"), WIDE = index("EU0009658186", "EURO STOXX Index (Kurs) (EUR)", "Europa"),
            NIKKEI = index("JP9010C00002", "Nikkei225©", "Japan");
    /** Comdirect says of these neither where they are at home nor, for some of them, the right line of business. */
    private static final MarketIndex CARS_DE = index("DE0009660084", "DAXsector All Automobile"), CARS_EU = index("CH0009093821", "STOXX Europe 600 Automobiles"),
            CARS_US = index("XC0006881061", "Dow Jones U.S. Automobiles"), TRADE = index("DE0009660340", "DAXsector Retail"), ONLINE = index("DE0007238081", "DAXsubsector Retail, Internet");

    private static final String BMW = "DE0005190003", MERCEDES = "DE0007100000", VW = "DE0007664039", STELLANTIS = "NL00150001Q9", RENAULT = "FR0000131906", FORD = "US3453708600", GM = "US37045V1008", TOYOTA = "JP3633400001";

    private final Map<String, IndexComposition> members = new LinkedHashMap<>();
    private final MarketMap map = MarketMap.of(new IndexCatalog(AT, "Test", "", List.of(
            with(SP500, FORD, GM, "US5949181045", "IE000S9YS762"), with(DAX, BMW, MERCEDES, VW, "DE0007164600"), with(EURO, BMW, STELLANTIS, "FR0000120271"), with(WIDE, BMW, STELLANTIS, RENAULT), with(NIKKEI, TOYOTA),
            with(CARS_DE, BMW, MERCEDES, VW), with(CARS_EU, BMW, STELLANTIS), with(CARS_US, FORD, GM, "XX0000000017"), with(TRADE, "XX0000000011", "XX0000000012"), with(ONLINE, "XX0000000011"))),
            isin -> Optional.ofNullable(members.get(isin)));

    @Test
    void withoutAChoiceItIsTheUsaAndACountryOfEuropeIsMeasuredByEurope() {
        assertEquals("USA", home(Filter.ALL));
        assertEquals("USA", home(Filter.ALL.withRegion("Nord- und Südamerika")));
        assertEquals("USA", home(Filter.ALL.withRegion("Welt")), "no place at all");
        assertEquals("Deutschland", home(Filter.ALL.withCountry("Deutschland")));
        assertEquals("Europa", home(Filter.ALL.withRegion("Europa")));
        assertEquals("Europa", home(Filter.ALL.withCountry("Frankreich")));
        assertEquals("Europa", home(Filter.ALL.withPlace(Place.region("Euroraum", Set.of("DE", "FR", "NL")))));
        assertEquals("Japan", home(Filter.ALL.withCountry("Japan")));
        assertEquals("Deutschland", home(Filter.ALL.withPlace(map.index(DAX.isin()).orElseThrow().place())));
        assertEquals("USA", home(Filter.ALL.withPlace(map.index(SP500.isin()).orElseThrow().place())), "although not all of its companies are American");
        assertEquals("Europa", home(Filter.ALL.withPlace(map.index(EURO.isin()).orElseThrow().place())));
    }

    @Test
    void theIndexesOfOtherPlacesStandBesideItAndAreNeverPartOfIt() {
        Shelf usa = shelf(Filter.ALL, "Autos"), germany = shelf(Filter.ALL.withCountry("Deutschland"), "Autos"), europe = shelf(Filter.ALL.withRegion("Europa"), "Autos");
        assertEquals(List.of(CARS_US.isin()), isins(usa.own()));
        assertEquals(List.of(CARS_DE.isin(), CARS_EU.isin()), isins(usa.others()));
        assertEquals(List.of(FORD, GM, "XX0000000017"), companies(usa));
        assertEquals(List.of(CARS_DE.isin()), isins(germany.own()));
        assertEquals(List.of(), isins(germany.others()), "a chosen country leaves out the others");
        assertEquals(List.of(BMW, MERCEDES, VW), companies(germany));
        assertEquals(List.of(CARS_EU.isin()), isins(europe.own()), "the German one does not stand for Europe");
        assertEquals(List.of(CARS_DE.isin()), isins(europe.others()));
        assertEquals(List.of(BMW, MERCEDES, VW, STELLANTIS, RENAULT), companies(europe));
    }

    @Test
    void ofSeveralIndexesTheOneWithTheMostCompaniesComesFirst() {
        assertEquals(List.of(TRADE.isin(), ONLINE.isin()), isins(shelf(Filter.ALL.withCountry("Deutschland"), "Handel").own()));
    }

    /** The prices of these are kept; of the others nobody knows any before somebody asks for the line of business. */
    @Test
    void theCompaniesOfTheBigIndexesAreKnownByName() {
        assertEquals(Set.of(FORD, GM), shelf(Filter.ALL, "Autos").kept());
        assertEquals(Set.of(BMW, STELLANTIS, RENAULT), shelf(Filter.ALL.withRegion("Europa"), "Autos").kept(), "not only the fifty biggest");
        assertEquals(List.of("sp500"), Home.of(Filter.ALL, map).known(map), "the one of the demo mode is not there");
        assertEquals(List.of("dax"), Home.of(Filter.ALL.withCountry("Deutschland"), map).known(map));
        assertEquals(companies(shelf(Filter.ALL, "Autos")), BranchBoard.companies(map, Home.of(Filter.ALL, map), "Autos").stream().map(MarketMap.Company::isin).toList());
    }

    /** In the demo mode there is no Euro Stoxx. */
    @Test
    void withoutItsUsualIndexesAPlaceIsMeasuredByThoseThereAre() {
        MarketMap little = MarketMap.of(new IndexCatalog(AT, "Test", "", List.of(with(DAX, BMW, MERCEDES), with(CARS_DE, BMW, MERCEDES))), isin -> Optional.ofNullable(members.get(isin)));
        assertEquals(Set.of(BMW, MERCEDES), Home.of(Filter.ALL.withRegion("Europa"), little).priced(little).keySet());
        assertEquals(Map.of(), Home.of(Filter.ALL, little).priced(little));
    }

    /** Nobody reads the prices of Japan unasked. Whoever looks at it gets them by its best known index. */
    @Test
    void elsewhereTheCompaniesOfTheBestKnownIndexesStandForThePlace() {
        Shelf japan = shelf(Filter.ALL.withCountry("Japan"), "Autos");
        assertEquals(List.of(TOYOTA), companies(japan));
        assertEquals(Set.of(TOYOTA), japan.kept());
        assertEquals(List.of(), japan.own());
        assertEquals(List.of(), Home.of(Filter.ALL.withCountry("Japan"), map).known(map));
        assertEquals(Set.of(TOYOTA), Home.of(Filter.ALL.withRegion("Asien"), map).priced(map).keySet());
        assertEquals(Map.of(), Home.of(Filter.ALL.withCountry("Kanada"), map).priced(map), "no index, so nobody");
    }

    /** Linde has its seat in Ireland and is one of the large American companies. */
    @Test
    void aCompanyInABigIndexIsAtHomeThereWhereverItsSeatIs() {
        assertEquals(List.of("IE000S9YS762"), companies(shelf(Filter.ALL, "Chemie")));
        assertTrue(BranchBoard.of(map, Filter.ALL).shelf("Handel").orElseThrow().companies().isEmpty(), "it has indexes elsewhere alone");
        assertTrue(BranchBoard.of(map, Filter.ALL.withCountry("Japan")).shelf("Chemie").isEmpty(), "nothing there, so no line");
    }

    /** Of many companies in Toronto or Hong Kong nobody has told the program what they do. They are in no line, and that is said. */
    @Test
    void companiesWhoseBusinessNobodyKnowsAreCounted() {
        assertEquals(0, BranchBoard.of(map, Filter.ALL).unknown(), "none of the four big American ones");
        MarketMap japan = MarketMap.of(new IndexCatalog(AT, "Test", "", List.of(with(NIKKEI, TOYOTA, "JP0000000017"))), isin -> Optional.ofNullable(members.get(isin)));
        BranchBoard board = BranchBoard.of(japan, Filter.ALL.withCountry("Japan"));
        assertEquals(2, board.priced());
        assertEquals(1, board.unknown());
    }

    /** The same line of business is chosen in the window, but the list shows all of them. */
    @Test
    void whatIsChosenBesideThePlaceLeavesNothingOut() {
        assertEquals(BranchBoard.of(map, Filter.ALL), BranchBoard.of(map, Filter.ALL.withSector("Chemie").withText("dax")));
    }

    private String home(Filter filter) {
        return Home.of(filter, map).name();
    }

    private Shelf shelf(Filter filter, String name) {
        return BranchBoard.of(map, filter).shelf(name).orElseThrow();
    }

    private static List<String> isins(List<MarketMap.IndexEntry> entries) {
        return entries.stream().map(entry -> entry.index().isin()).toList();
    }

    private static List<String> companies(Shelf shelf) {
        return shelf.companies().stream().map(MarketMap.Company::isin).toList();
    }

    private MarketIndex with(MarketIndex index, String... isins) {
        // Their names keep the order in which they are written here.
        members.put(index.isin(), new IndexComposition(index.isin(), index.name(), AT, IndexComposition.Status.COMPLETE, isins.length,
                Stream.of(isins).map(isin -> new IndexMember(isin, name(isin), null, null, null)).toList(), "Test", null));
        return index;
    }

    private static String name(String isin) {
        int place = List.of(BMW, MERCEDES, VW, STELLANTIS, RENAULT, FORD, GM).indexOf(isin);
        return place >= 0 ? "A" + place : "B" + isin;
    }

    private static MarketIndex index(String isin, String name, String... places) {
        return new MarketIndex(isin, name, "", null, null, null, Stream.of(places).map(place -> new IndexFilter("region", place, place)).toList());
    }
}
