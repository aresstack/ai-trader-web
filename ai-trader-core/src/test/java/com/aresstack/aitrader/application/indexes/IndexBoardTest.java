package com.aresstack.aitrader.application.indexes;

import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.indexes.IndexBoard.Item;
import com.aresstack.aitrader.application.indexes.IndexBoard.Order;
import com.aresstack.aitrader.application.indexes.IndexBoard.Shelf;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketIndex.IndexFilter;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The headings of the index list and what stands below them. */
class IndexBoardTest {
    private final IndexGuide guide = IndexGuide.bundled();

    @Test
    void theBestKnownOfEachCountryStandAtOnceAndTheOthersOnRequest() {
        List<Shelf> board = IndexBoard.of(all(), Order.PLACE, guide);

        assertEquals(List.of("Deutschland", "USA", "Vor und nach der Börse", "Europa", "Asien", "Kanada und Südamerika", "Welt",
                "Branchen Deutschland", "Branchen Europa", "Branchen USA"), board.stream().map(Shelf::name).toList());
        assertEquals(List.of("DAX", "MDAX", "SDAX", "TecDAX", "VDAX-New"), names(board.getFirst().main()));
        assertEquals(List.of("S&P 500", "Nasdaq 100", "Dow Jones", "Nasdaq Composite", "VIX"), names(board.get(1).main()));
        assertEquals(9, board.getFirst().rest().size());
        assertEquals("Auto", board.get(7).items().getFirst().name(), "The heading says the country already.");
        assertEquals(guide.size(), board.stream().mapToInt(shelf -> shelf.items().size()).sum(), "Every index stands below exactly one heading.");
    }

    @Test
    void nobodyHasToAskForOneOrTwoMore() {
        for (Shelf shelf : IndexBoard.of(all(), Order.PLACE, guide)) assertTrue(shelf.rest().isEmpty() || shelf.rest().size() > 2, shelf.name() + ": " + names(shelf.rest()));
        List<Shelf> few = IndexBoard.of(entries(index("DE0007203325"), index("DE0008469602")), Order.PLACE, guide);
        assertEquals(List.of("CDAX", "Prime All Share"), names(few.getFirst().main()), "A heading never stands above nothing.");
    }

    @Test
    void byLineOfBusinessTheSameTradeOfAllCountriesStandsTogether() {
        List<Shelf> board = IndexBoard.of(all(), Order.SECTOR, guide);

        Shelf cars = board.stream().filter(shelf -> shelf.name().equals("Auto")).findFirst().orElseThrow();
        assertEquals(List.of("Auto Deutschland", "Auto Europa", "Auto USA"), names(cars.items()));
        assertTrue(board.stream().flatMap(shelf -> shelf.items().stream()).noneMatch(item -> item.name().equals("DAX")), "The DAX stands for no line of business.");
        assertEquals(board.stream().map(Shelf::name).sorted(String.CASE_INSENSITIVE_ORDER).toList(), board.stream().map(Shelf::name).toList());
    }

    @Test
    void anIndexNobodyHasWrittenDownFindsItsHeadingByItsCountry() {
        List<Shelf> board = IndexBoard.of(entries(index("DE0008469008"), index("US6488151084"), index("DE0009660084"),
                added("XX0000000001", "Neuer US-Index 25 Performance-Index", region("USA")),
                added("XX0000000002", "Demo Industrie", region("Demoland"), sector("Industrie")),
                added("XX0000000003", "Demo-Index 12", region("Demoland")),
                added("XX0000000004", "Neuer Autoindex", region("Deutschland"), sector("Automobile")),
                added("XX0000000005", "Ohne alles")), Order.PLACE, guide);

        assertEquals(List.of("Deutschland", "USA", "Welt", "Demoland", "Branchen Deutschland", "Branchen Demoland"), board.stream().map(Shelf::name).toList());
        assertEquals(List.of("S&P 500", "Neuer US-Index 25"), names(board.get(1).main()));
        assertEquals(List.of("Demo-Index 12"), names(board.get(3).main()));
        assertEquals(List.of("Auto", "Neuer Autoindex"), names(board.get(4).main()));
    }

    private List<MarketMap.IndexEntry> all() {
        return entries(guide.all().stream().map(about -> index(about.isin())).toArray(MarketIndex[]::new));
    }

    private static List<MarketMap.IndexEntry> entries(MarketIndex... indexes) {
        return MarketMap.of(new IndexCatalog(Instant.parse("2026-12-30T08:00:00Z"), "Test", "", List.of(indexes)), isin -> Optional.empty()).indexes();
    }

    private static MarketIndex index(String isin) {
        return added(isin, "Name bei comdirect " + isin);
    }

    private static MarketIndex added(String isin, String name, IndexFilter... filters) {
        return new MarketIndex(isin, name, "", null, null, null, new ArrayList<>(List.of(filters)));
    }

    private static IndexFilter region(String label) {
        return new IndexFilter("region", label, label);
    }

    private static IndexFilter sector(String label) {
        return new IndexFilter("sector", label, label);
    }

    private static List<String> names(List<Item> items) {
        return items.stream().map(Item::name).toList();
    }
}
