package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.news.story.MarketPart;
import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.research.sectors.StockSectors;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.MarketScope;
import com.aresstack.aitrader.domain.MarketScope.Place;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which companies an index chosen in another window stands for. Index and companies are invented. */
class MarketPartsTest {
    private static final String INDEX = "XX000DEMOIDX";

    private final List<IndexComposition> lists = new ArrayList<>();
    private final AtomicInteger read = new AtomicInteger(), told = new AtomicInteger();
    private IndexComposition next;
    private final IndexDirectory indexes = new IndexDirectory(progress -> IndexCatalog.empty(), new IndexMembersPort() {
        @Override public IndexComposition collectMembers(MarketIndex index) {
            return next;
        }

        @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
            return new IndexComposition.Change(from.indexIsin(), from.collectedAt(), to.collectedAt(), List.of(), List.of(), 0);
        }
    }, new IndexDataStore() {
        @Override public Optional<IndexCatalog> loadCatalog() {
            return Optional.of(new IndexCatalog(Instant.EPOCH, "", "", List.of(new MarketIndex(INDEX, "Musterindex", "", null, null, null, List.of()))));
        }

        @Override public void saveCatalog(IndexCatalog catalog) {
        }

        @Override public Optional<IndexComposition> latestComposition(String isin) {
            return lists.stream().findFirst();
        }

        @Override public List<IndexComposition> compositionHistory(String isin) {
            read.incrementAndGet();
            return List.copyOf(lists);
        }

        @Override public void appendComposition(IndexComposition composition) {
            lists.addFirst(composition);
        }
    });

    private static IndexComposition list(int counted, String... members) {
        return new IndexComposition(INDEX, "Musterindex", Instant.EPOCH, members.length < counted ? IndexComposition.Status.PARTIAL : IndexComposition.Status.COMPLETE, counted,
                Arrays.stream(members).map(isin -> new IndexMember(isin, "", null, null, null)).toList(), "", null);
    }

    private static MarketScope at(String... countries) {
        return MarketScope.ALL.withPlace(Place.index(INDEX, "Musterindex", Set.of(countries)));
    }

    @Test void theMembersOfAnIndexAreReadOnceAndAgainWhenTheyChange() {
        lists.add(list(2, "XX000DEMO001", "XX000DEMO002"));
        try (MarketParts parts = new MarketParts(indexes, new StockSectors(), told::incrementAndGet)) {
            for (int time = 0; time < 3; time++) assertEquals(Set.of("XX000DEMO001", "XX000DEMO002"), parts.of(at()).members());
            assertEquals(1, read.get(), "the window asks with every new headline");
            assertTrue(MarketParts.obstacle(parts.of(at())).isEmpty());

            next = list(1, "XX000DEMO003");
            indexes.refreshComposition(INDEX);
            assertEquals(1, told.get());
            assertEquals(Set.of("XX000DEMO003"), parts.of(at()).members());
        }
        indexes.refreshComposition(INDEX);
        assertEquals(1, told.get(), "a closed window is not told");
    }

    @Test void withoutItsMembersAnIndexStandsForItsCountries() {
        lists.add(list(100, "XX000DEMO001"));
        try (MarketParts parts = new MarketParts(indexes, new StockSectors(), told::incrementAndGet)) {
            MarketPart german = parts.of(at("DE"));
            assertEquals(Set.of(), german.members(), "one of a hundred says less than the country");
            assertTrue(MarketParts.obstacle(german).isEmpty());
            assertEquals("Welche Werte zu „Musterindex“ gehören, weiß das Programm gerade nicht.", MarketParts.obstacle(parts.of(at())).orElseThrow());
        }
        try (MarketParts none = new MarketParts(null, new StockSectors(), told::incrementAndGet)) {
            assertTrue(none.of(at("DE")).members().isEmpty());
            assertTrue(MarketParts.obstacle(none.of(MarketScope.ALL)).isEmpty());
            assertTrue(MarketParts.obstacle(none.of(MarketScope.ALL.withPlace(Place.country("JP", "Japan")))).isEmpty());
        }
    }
}
