package com.aresstack.aitrader.analysis.research.indexes;

import com.aresstack.aitrader.analysis.research.indexes.BranchMeasure.Gap;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Shares;
import com.aresstack.aitrader.analysis.research.screener.StockFacts;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.MarketMap.Filter;
import com.aresstack.aitrader.application.indexes.BranchBoard;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketIndex.IndexFilter;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

/** What each line of business is measured by: an index of its place, else its companies, else nothing and why. All prices are invented. */
class BranchMeasureTest {
    private static final Instant AT = Instant.parse("2031-03-10T08:00:00Z");
    private static final LocalDate LAST = LocalDate.of(2031, 3, 10);
    private static final MarketIndex SP500 = index("US6488151084", "S&P 500 INDEX,RTH", "USA");
    /** Comdirect names no place for these; the guide of the program does. */
    private static final MarketIndex FOOD_US = index("XC0006882010", "Dow Jones U.S. Food"), INTERNET = index("XC0006606468", "Dow Jones Internet Composite"),
            SERVICES = index("XC0009654986", "Dow Jones Internet Services"), CARS_EU = index("CH0009093821", "STOXX Europe 600 Automobiles");
    // Real companies, because the program looks up their industry by the ISIN.
    private static final String COKE = "US1912161007", PEPSI = "US7134481081", MONDELEZ = "US6092071058", FORD = "US3453708600", GM = "US37045V1008", TESLA = "US88160R1014",
            NVIDIA = "US67066G1040", AMD = "US0079031078", NEWMONT = "US6516391066";

    private final Map<String, IndexComposition> members = new HashMap<>();
    private final Map<String, StockFacts> indexes = new HashMap<>();
    private final MarketMap map = MarketMap.of(new IndexCatalog(AT, "Test", "", List.of(
            with(SP500, COKE, PEPSI, MONDELEZ, FORD, GM, TESLA, NVIDIA, AMD), with(FOOD_US, COKE, PEPSI, MONDELEZ, "XX0000000011"),
            with(INTERNET, "XX0000000021", "XX0000000022", "XX0000000023"), with(SERVICES, "XX0000000021"), with(CARS_EU, "XX0000000031", NEWMONT))),
            isin -> Optional.ofNullable(members.get(isin)));
    private final MarketFacts home = home(COKE, PEPSI, MONDELEZ, FORD, GM, TESLA, NVIDIA, AMD);

    @Test
    void theIndexOfThePlaceStandsForIt() {
        days(FOOD_US, i -> 1000 + i);
        BranchMeasure food = measure("Lebensmittel und Getränke");
        assertEquals("Lebensmittel USA", food.index().name());
        assertNull(food.course());
        assertEquals(1299, food.facts().close(0));
        assertNull(food.gap());
    }

    @Test
    void withoutAnIndexItIsComputedFromItsCompaniesAndSaysSo() {
        days(CARS_EU, i -> 500 - i);
        BranchMeasure cars = measure("Autos");
        assertNull(cars.index(), "the European index does not stand for the American companies");
        assertEquals(List.of("Auto Europa"), cars.shelf().others().stream().map(MarketMap.IndexEntry::name).toList());
        assertEquals(3, cars.course().shares());
        assertEquals(3, cars.course().of());
        assertEquals(cars.course().facts(), cars.facts());
        assertEquals(home.average(List.of(share(FORD), share(GM), share(TESLA)), 1, 0), cars.facts().change(1, 0), 1e-9);
    }

    @Test
    void anIndexWithoutPricesGivesWayToTheCompanies() {
        BranchMeasure food = measure("Lebensmittel und Getränke");
        assertNull(food.index());
        assertEquals(3, food.course().shares());
        indexes.put(FOOD_US.isin(), Shares.share(FOOD_US.isin(), 300, LAST.minusMonths(2), null, null, i -> 1000, i -> 0, 1));
        assertNull(measure("Lebensmittel und Getränke").index(), "nor does one count whose last price is two months old");
    }

    @Test
    void ofSeveralIndexesTheLargestWithPricesCountsAndTheyAreNeverMixed() {
        days(SERVICES, i -> 300);
        assertEquals(SERVICES.isin(), measure("Internet").index().index().isin(), "as long as nobody has the days of the larger one");
        days(INTERNET, i -> 700 + i);
        BranchMeasure internet = measure("Internet");
        assertEquals(INTERNET.isin(), internet.index().index().isin());
        assertEquals(999, internet.facts().close(0));
        assertEquals(2, internet.shelf().own().size());
    }

    @Test
    void whatCannotBeMeasuredSaysWhy() {
        assertEquals(Gap.FEW, measure("Halbleiter").gap(), "two companies are no line of business");
        assertNull(measure("Halbleiter").facts());
        assertEquals(Gap.UNREAD, measure("Internet").gap(), "it has indexes, their days are on their way");
        BranchMeasure cars = BranchMeasure.of(BranchBoard.of(map, Filter.ALL), indexes::get, home(COKE, FORD)).stream().filter(one -> one.shelf().name().equals("Autos")).findFirst().orElseThrow();
        assertEquals(Gap.UNREAD, cars.gap(), "one of three companies has its days");
        assertEquals(Gap.UNREAD, BranchMeasure.of(BranchBoard.of(map, Filter.ALL), indexes::get, null).stream().filter(one -> one.shelf().name().equals("Autos")).findFirst().orElseThrow().gap());
    }

    /** Ticket 636: with "USA" chosen, "Essen und Trinken" had 23 companies and no index. */
    @Test
    void foodInTheUsaHasItsIndex() {
        days(FOOD_US, i -> 1000 + i);
        BranchMeasure food = BranchMeasure.of(BranchBoard.of(map, Filter.ALL.withCountry("USA")), indexes::get, home).stream().filter(one -> one.shelf().name().equals("Lebensmittel und Getränke"))
                .findFirst().orElseThrow();
        assertNotNull(food.index());
        assertEquals(1, food.shelf().indexes().size());
        assertEquals(4, food.shelf().companies().size(), "with the one that is in no large index");
    }

    private BranchMeasure measure(String name) {
        return BranchMeasure.of(BranchBoard.of(map, Filter.ALL), indexes::get, home).stream().filter(one -> one.shelf().name().equals(name)).findFirst().orElseThrow();
    }

    private StockFacts share(String isin) {
        return home.find(isin).orElseThrow();
    }

    private void days(MarketIndex index, java.util.function.IntToDoubleFunction close) {
        indexes.put(index.isin(), Shares.share(index.isin(), 300, LAST, null, null, close, i -> 0, 1));
    }

    private static MarketFacts home(String... isins) {
        List<StockFacts> shares = new ArrayList<>();
        for (int i = 0; i < isins.length; i++) {
            double step = i + 1;
            shares.add(Shares.share(isins[i], 300, LAST, null, Shares.figures(isins[i], 1e6 * step, 0, 0), day -> 100 + step * Math.sin(day * step), day -> 1000, 1));
        }
        return Shares.market(shares.toArray(StockFacts[]::new));
    }

    private MarketIndex with(MarketIndex index, String... isins) {
        members.put(index.isin(), new IndexComposition(index.isin(), index.name(), AT, IndexComposition.Status.COMPLETE, isins.length,
                Stream.of(isins).map(isin -> new IndexMember(isin, isin, null, null, null)).toList(), "Test", null));
        return index;
    }

    private static MarketIndex index(String isin, String name, String... places) {
        return new MarketIndex(isin, name, "", null, null, null, Stream.of(places).map(place -> new IndexFilter("region", place, place)).toList());
    }
}
