package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class JsonIndexDataStoreTest {
    private static final MarketIndex DAX = new MarketIndex("DE0008469008", "DAX", "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008",
            "Deutschland", 40, "20735", List.of(new MarketIndex.IndexFilter("region", "de", "Deutschland")));

    private static IndexComposition snapshot(Instant at, IndexComposition.Status status, String... isins) {
        List<IndexMember> members = new ArrayList<>();
        for (String isin : isins) members.add(new IndexMember(isin, "Firma " + isin, "1" + isin.substring(2, 6), "20735", "https://www.comdirect.de/inf/aktien/" + isin));
        return new IndexComposition(DAX.isin(), DAX.name(), at, status, 40, members, "Comdirect", status == IndexComposition.Status.ERROR ? "Zeitüberschreitung" : null);
    }

    @Test void keepsEverySnapshotAndServesTheNewestFirst(@TempDir Path directory) throws Exception {
        JsonIndexDataStore store = new JsonIndexDataStore(directory);
        assertTrue(store.loadCatalog().isEmpty());
        store.saveCatalog(new IndexCatalog(Instant.parse("2026-12-19T10:00:00Z"), "Comdirect", "https://www.comdirect.de/inf/maerkte/indizes.html", List.of(DAX)));
        IndexCatalog loaded = store.loadCatalog().orElseThrow();
        assertEquals(List.of(DAX), loaded.indexes());
        assertEquals(Instant.parse("2026-12-19T10:00:00Z"), loaded.collectedAt());

        store.appendComposition(snapshot(Instant.parse("2026-12-18T09:00:00Z"), IndexComposition.Status.COMPLETE, "DE0007164600", "DE0008404005"));
        store.appendComposition(snapshot(Instant.parse("2026-12-19T09:00:00Z"), IndexComposition.Status.PARTIAL, "DE0007164600"));
        store.appendComposition(snapshot(Instant.parse("2026-12-19T09:00:00Z"), IndexComposition.Status.ERROR));
        List<IndexComposition> history = store.compositionHistory("DE0008469008");
        assertEquals(3, history.size(), "snapshots are appended, never overwritten");
        assertEquals(Instant.parse("2026-12-19T09:00:00Z"), history.get(0).collectedAt());
        assertEquals(IndexComposition.Status.COMPLETE, history.get(2).status());
        assertEquals("Zeitüberschreitung", history.stream().filter(c -> c.status() == IndexComposition.Status.ERROR).findFirst().orElseThrow().error());
        IndexMember sap = history.get(2).member("DE0007164600").orElseThrow();
        assertEquals("10007", sap.notationId());
        assertEquals("20735", sap.notationIndexId());
        try (var files = Files.list(directory.resolve("index-memberships").resolve("DE0008469008"))) {
            assertEquals(3, files.filter(f -> f.toString().endsWith(".json")).count());
        }
    }

    @Test void ofEqualListsOnlyTheFirstAndTheLastStay(@TempDir Path directory) {
        JsonIndexDataStore store = new JsonIndexDataStore(directory);
        IndexComposition.Status complete = IndexComposition.Status.COMPLETE;
        for (int day = 1; day <= 5; day++) {
            store.appendComposition(snapshot(Instant.parse("2026-12-0" + day + "T09:00:00Z"), complete, "DE0007164600", "DE0008404005"));
        }
        store.appendComposition(snapshot(Instant.parse("2026-12-06T09:00:00Z"), complete, "DE0007164600", "DE000A1EWWW0"));
        store.appendComposition(snapshot(Instant.parse("2026-12-07T09:00:00Z"), complete, "DE0007164600", "DE000A1EWWW0"));
        List<Instant> kept = store.compositionHistory(DAX.isin()).stream().map(IndexComposition::collectedAt).toList();
        assertEquals(List.of("2026-12-07T09:00:00Z", "2026-12-06T09:00:00Z", "2026-12-05T09:00:00Z", "2026-12-01T09:00:00Z"),
                kept.stream().map(Instant::toString).toList());
        assertEquals(kept, new JsonIndexDataStore(directory).compositionHistory(DAX.isin()).stream().map(IndexComposition::collectedAt).toList(),
                "the files say the same as the memory");
    }

    @Test void directoryRefreshesStoreAndReportChanges(@TempDir Path directory) {
        JsonIndexDataStore store = new JsonIndexDataStore(directory);
        List<IndexComposition> served = new ArrayList<>(List.of(
                snapshot(Instant.parse("2026-12-18T09:00:00Z"), IndexComposition.Status.COMPLETE, "DE0007164600", "DE0008404005"),
                snapshot(Instant.parse("2026-12-19T09:00:00Z"), IndexComposition.Status.COMPLETE, "DE0007164600", "DE000A1EWWW0")));
        IndexCatalogPort catalogPort = progress -> {
            progress.report(1, 1, "Deutschland", 1);
            return new IndexCatalog(Instant.now(), "Comdirect", "", List.of(DAX));
        };
        IndexMembersPort membersPort = new IndexMembersPort() {
            @Override public IndexComposition collectMembers(MarketIndex index) {
                return served.remove(0);
            }

            @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
                List<IndexMember> added = to.members().stream().filter(m -> from.member(m.isin()).isEmpty()).toList();
                List<IndexMember> removed = from.members().stream().filter(m -> to.member(m.isin()).isEmpty()).toList();
                return new IndexComposition.Change(from.indexIsin(), from.collectedAt(), to.collectedAt(), added, removed, 1);
            }
        };
        IndexDirectory directoryService = new IndexDirectory(catalogPort, membersPort, store);
        List<IndexDirectory.Event> events = new ArrayList<>();
        directoryService.observe(events::add);
        assertTrue(directoryService.catalog().isEmpty());
        assertEquals(1, directoryService.refreshCatalog().indexes().size());
        assertEquals(1, directoryService.catalog().indexes().size(), "catalog persisted");
        IndexComposition first = directoryService.refreshComposition("DE0008469008");
        assertEquals(2, first.members().size());
        IndexComposition second = directoryService.refreshComposition("DE0008469008");
        assertEquals(second, directoryService.composition("DE0008469008").orElseThrow());
        IndexDirectory.Event.CompositionUpdated updated = events.stream()
                .filter(IndexDirectory.Event.CompositionUpdated.class::isInstance)
                .map(IndexDirectory.Event.CompositionUpdated.class::cast).reduce((a, b) -> b).orElseThrow();
        assertTrue(updated.change().isPresent(), "second complete snapshot is compared with the first");
        assertEquals(List.of("DE000A1EWWW0"), updated.change().get().added().stream().map(IndexMember::isin).toList());
        assertEquals(List.of("DE0008404005"), updated.change().get().removed().stream().map(IndexMember::isin).toList());
        assertEquals(2, directoryService.history("DE0008469008").size());
        assertThrows(IllegalArgumentException.class, () -> directoryService.refreshComposition("XX0000000000"));
    }
}
