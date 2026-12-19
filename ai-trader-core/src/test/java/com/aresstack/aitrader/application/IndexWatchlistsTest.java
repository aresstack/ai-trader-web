package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.application.port.IndexMemberResolver;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.application.port.WatchlistStore;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexComposition.Status;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class IndexWatchlistsTest {
    private static final String DAX = "DE0008469008";
    private static final String MDAX = "DE0008467416";
    private static final Instant T1 = Instant.parse("2026-12-18T17:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-19T08:00:00Z");
    private static final Instant NOW = Instant.parse("2026-12-19T09:00:00Z");

    private final MemoryIndexStore indexStore = new MemoryIndexStore();
    private final AtomicReference<IndexComposition> nextCollection = new AtomicReference<>();
    private final IndexDirectory directory = new IndexDirectory(progress -> catalog(), new IndexMembersPort() {
        @Override public IndexComposition collectMembers(MarketIndex index) { return nextCollection.get(); }
        @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
            return new IndexComposition.Change(to.indexIsin(), from.collectedAt(), to.collectedAt(), List.of(), List.of(), 0);
        }
    }, indexStore);
    private final List<Watchlist> saved = new ArrayList<>();
    private final Watchlists watchlists = new Watchlists(new WatchlistStore() {
        @Override public List<Watchlist> load() { return new ArrayList<>(saved); }
        @Override public void save(List<Watchlist> lists) { saved.clear(); saved.addAll(lists); }
    });
    private final IndexWatchlists service = new IndexWatchlists(directory, watchlists, IndexPreset.GERMAN_BENCHMARKS,
            Clock.fixed(NOW, ZoneOffset.UTC));
    private final List<String> resolved = new ArrayList<>();
    private final IndexMemberResolver resolver = member -> {
        resolved.add(member.isin());
        if (member.isin().startsWith("XX")) return Optional.empty();
        return Optional.of(entry(member.name(), member.isin()));
    };

    @Test void resolvesPresetsAgainstTheCatalogByIsinOrName() {
        IndexCatalog catalog = new IndexCatalog(T1, "Test", "", List.of(
                index("DE000OTHER01", "MDAX®"), index(DAX, "DAX Performance-Index"), index("DE000TEC0001", "TecDAX Index")));
        assertEquals(DAX, preset("DAX").resolve(catalog).orElseThrow().isin(), "by ISIN");
        assertEquals("DE000OTHER01", preset("MDAX").resolve(catalog).orElseThrow().isin(), "by name when the ISIN differs");
        assertEquals("DE000TEC0001", preset("TecDAX").resolve(catalog).orElseThrow().isin());
        assertTrue(preset("SDAX").resolve(catalog).isEmpty(), "not collected stays empty");
        assertTrue(preset("DAX").resolve(IndexCatalog.empty()).isEmpty());
    }

    @Test void missingDataIsReportedAndCreatesNothing() {
        assertTrue(service.states().stream().allMatch(state -> state.index().isEmpty() && state.composition().isEmpty()));
        assertThrows(IllegalStateException.class, () -> service.synchronize(DAX, resolver));
        assertTrue(service.provisionDefaults(resolver).isEmpty());
        assertEquals(List.of(Watchlists.DEFAULT_NAME), names());

        // Members known, but none resolvable at the broker: no empty index list either.
        indexStore.saveCatalog(catalog());
        indexStore.appendComposition(composition(DAX, T1, Status.COMPLETE, member("XX0000000001", "Unbekannt")));
        assertThrows(IllegalStateException.class, () -> service.synchronize(DAX, resolver));
        assertTrue(service.provisionDefaults(resolver).isEmpty());
        assertEquals(List.of(Watchlists.DEFAULT_NAME), names());
    }

    @Test void freshInstallationGetsPresetListsAheadOfTheDefaultList() {
        indexStore.saveCatalog(catalog());
        indexStore.appendComposition(composition(DAX, T1, Status.COMPLETE, member("DE0007164600", "SAP"), member("DE0007236101", "Siemens")));
        indexStore.appendComposition(composition(MDAX, T1, Status.PARTIAL, member("DE0005470306", "Hensoldt"), member("XX0000000002", "Fehlt")));

        List<IndexWatchlists.SyncResult> results = service.provisionDefaults(resolver);

        assertEquals(2, results.size());
        assertEquals(List.of("DAX", "MDAX", Watchlists.DEFAULT_NAME), names());
        Watchlist dax = watchlists.all().get(0);
        assertEquals(DAX, dax.index().orElseThrow().indexIsin());
        assertEquals(T1, dax.index().orElseThrow().compositionAt());
        assertEquals(NOW, dax.index().orElseThrow().syncedAt());
        assertEquals(List.of("DE0007164600", "DE0007236101"), dax.entries().stream().map(WatchlistEntry::isin).toList());
        assertEquals(List.of("Fehlt"), results.get(1).unresolved());
        assertFalse(results.get(1).complete());
        assertFalse(service.untouched());
        assertTrue(service.provisionDefaults(resolver).isEmpty(), "only once");
        assertEquals(List.of("DAX"), service.memberships().get("DE0007164600"));
        assertEquals(List.of("MDAX"), service.memberships().get("DE0005470306"));
    }

    @Test void existingUserListsSuppressProvisioning() {
        indexStore.saveCatalog(catalog());
        indexStore.appendComposition(composition(DAX, T1, Status.COMPLETE, member("DE0007164600", "SAP")));
        Watchlist mine = watchlists.all().get(0);
        watchlists.add(mine.id(), entry("Gold", "XC0009655157"));

        assertTrue(service.provisionDefaults(resolver).isEmpty());
        assertEquals(List.of(Watchlists.DEFAULT_NAME), names());
    }

    @Test void updateAddsJoinedAndRemovesLeftMembersAndLeavesManualListsAlone() {
        indexStore.saveCatalog(catalog());
        indexStore.appendComposition(composition(DAX, T1, Status.COMPLETE, member("DE0007164600", "SAP"), member("DE0007236101", "Siemens")));
        Watchlist manual = watchlists.create("DAX");
        watchlists.add(manual.id(), entry("Siemens", "DE0007236101"));
        IndexWatchlists.SyncResult created = service.synchronize(DAX, resolver);
        assertTrue(created.created());
        assertEquals("DAX (Index)", created.watchlist().name(), "a manual list of the same name keeps its name");
        Watchlist moved = watchlists.replace(created.watchlist().move(0, 1).rename("Leitindex"));
        resolved.clear();

        nextCollection.set(composition(DAX, T2, Status.COMPLETE, member("DE0007164600", "SAP"), member("DE0008404005", "Allianz")));
        IndexWatchlists.SyncResult updated = service.refreshAndSynchronize(DAX, resolver);

        assertFalse(updated.created());
        assertEquals(List.of("Allianz"), updated.added());
        assertEquals(List.of("Siemens"), updated.removed());
        assertEquals(List.of("DE0008404005"), resolved, "members already in the list are not resolved again");
        Watchlist after = watchlists.find(moved.id()).orElseThrow();
        assertEquals("Leitindex", after.name(), "the user's name stays");
        assertEquals(List.of("SAP", "Allianz"), after.entries().stream().map(WatchlistEntry::instrumentName).toList());
        assertEquals(T2, after.index().orElseThrow().compositionAt());
        Watchlist untouchedManual = watchlists.find(manual.id()).orElseThrow();
        assertTrue(untouchedManual.index().isEmpty());
        assertEquals(List.of("Siemens"), untouchedManual.entries().stream().map(WatchlistEntry::instrumentName).toList());
    }

    @Test void incompleteSnapshotsAddButNeverRemove() {
        indexStore.saveCatalog(catalog());
        indexStore.appendComposition(composition(DAX, T1, Status.COMPLETE, member("DE0007164600", "SAP"), member("DE0007236101", "Siemens")));
        Watchlist list = service.synchronize(DAX, resolver).watchlist();
        watchlists.add(list.id(), entry("Eigener Wert ohne ISIN", ""));

        indexStore.appendComposition(composition(DAX, T2, Status.PARTIAL, member("DE0008404005", "Allianz")));
        IndexWatchlists.SyncResult result = service.synchronize(DAX, resolver);

        assertFalse(result.complete());
        assertTrue(result.removed().isEmpty());
        assertEquals(List.of("SAP", "Siemens", "Eigener Wert ohne ISIN", "Allianz"),
                watchlists.find(list.id()).orElseThrow().entries().stream().map(WatchlistEntry::instrumentName).toList());

        indexStore.appendComposition(composition(DAX, NOW, Status.COMPLETE, member("DE0008404005", "Allianz")));
        service.synchronize(DAX, resolver);
        assertEquals(List.of("Eigener Wert ohne ISIN", "Allianz"),
                watchlists.find(list.id()).orElseThrow().entries().stream().map(WatchlistEntry::instrumentName).toList(),
                "entries without ISIN were added by the user and stay");
    }

    @Test void anOlderSnapshotNeverOverwritesANewerOne() {
        indexStore.saveCatalog(catalog());
        indexStore.appendComposition(composition(DAX, T1, Status.COMPLETE, member("DE0007236101", "Siemens")));
        AtomicReference<Runnable> whileResolving = new AtomicReference<>();
        IndexMemberResolver slow = member -> {
            Runnable hook = whileResolving.getAndSet(null);
            if (hook != null) hook.run();
            return resolver.resolve(member);
        };
        Watchlist list = service.synchronize(DAX, resolver).watchlist();
        indexStore.appendComposition(composition(DAX, T1.plusSeconds(60), Status.COMPLETE, member("DE0008404005", "Allianz")));
        // While the older run resolves, a newer snapshot is collected and synchronised.
        whileResolving.set(() -> {
            indexStore.appendComposition(composition(DAX, T2, Status.COMPLETE, member("DE0007164600", "SAP")));
            service.synchronize(DAX, resolver);
        });
        IndexWatchlists.SyncResult older = service.synchronize(DAX, slow);

        assertTrue(older.added().isEmpty() && older.removed().isEmpty());
        Watchlist after = watchlists.find(list.id()).orElseThrow();
        assertEquals(List.of("SAP"), after.entries().stream().map(WatchlistEntry::instrumentName).toList());
        assertEquals(T2, after.index().orElseThrow().compositionAt());
    }

    @Test void presetRefreshLoadsTheCatalogWhenMissing() {
        nextCollection.set(composition(DAX, T2, Status.COMPLETE, member("DE0007164600", "SAP")));
        IndexWatchlists.SyncResult result = service.refreshAndSynchronize(preset("DAX"), resolver);
        assertEquals(1, result.watchlist().entries().size());
        assertFalse(directory.catalog().isEmpty());
        assertThrows(IllegalStateException.class, () ->
                service.refreshAndSynchronize(new IndexPreset("Nikkei", "JP9010C00002"), resolver));
    }

    private List<String> names() {
        return watchlists.all().stream().map(Watchlist::name).toList();
    }

    private static IndexPreset preset(String name) {
        return IndexPreset.GERMAN_BENCHMARKS.stream().filter(preset -> preset.name().equals(name)).findFirst().orElseThrow();
    }

    private static IndexCatalog catalog() {
        return new IndexCatalog(T1, "Test", "", List.of(index(DAX, "DAX"), index(MDAX, "MDAX")));
    }

    private static MarketIndex index(String isin, String name) {
        return new MarketIndex(isin, name, "https://example.invalid/" + isin, "Deutschland", null, null, List.of());
    }

    private static IndexMember member(String isin, String name) {
        return new IndexMember(isin, name, null, null, "");
    }

    private static IndexComposition composition(String isin, Instant at, Status status, IndexMember... members) {
        return new IndexComposition(isin, isin.equals(DAX) ? "DAX" : "MDAX", at, status, null, List.of(members), "Test", null);
    }

    private static WatchlistEntry entry(String name, String isin) {
        String key = isin.isEmpty() ? name.replaceAll("\\W", "") : isin;
        return new WatchlistEntry(name, new Listing(new ListingId(key + ".ETR"), key, "ETR", "Xetra", "EUR", null), isin);
    }

    /** Snapshots newest first, as the JSON store keeps them. */
    private static final class MemoryIndexStore implements IndexDataStore {
        private IndexCatalog catalog;
        private final Map<String, List<IndexComposition>> history = new java.util.HashMap<>();

        @Override public Optional<IndexCatalog> loadCatalog() { return Optional.ofNullable(catalog); }
        @Override public void saveCatalog(IndexCatalog value) { catalog = value; }
        @Override public Optional<IndexComposition> latestComposition(String indexIsin) {
            return compositionHistory(indexIsin).stream().findFirst();
        }
        @Override public List<IndexComposition> compositionHistory(String indexIsin) {
            return List.copyOf(history.getOrDefault(indexIsin, List.of()));
        }
        @Override public void appendComposition(IndexComposition composition) {
            history.computeIfAbsent(composition.indexIsin(), ignored -> new ArrayList<>()).add(0, composition);
        }
    }
}
