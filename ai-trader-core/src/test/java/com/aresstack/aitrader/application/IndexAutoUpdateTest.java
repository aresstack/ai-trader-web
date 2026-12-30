package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** The user never has to trigger a collection: first load, background refresh, members on demand, failures. */
class IndexAutoUpdateTest {
    private static final Instant NOW = Instant.parse("2026-12-19T20:00:00Z");
    private static final MarketIndex DAX = new MarketIndex("DE0008469008", "DAX Performance-Index",
            "https://www.comdirect.de/inf/indizes/werte/dax-index-DE0008469008", null, 40, null,
            List.of(new MarketIndex.IndexFilter("region", "de", "Deutschland")));
    private static final MarketIndex CAC = new MarketIndex("FR0003500008", "CAC 40",
            "https://www.comdirect.de/inf/indizes/werte/FR0003500008", null, 40, null, List.of());

    private final MemoryStore store = new MemoryStore();
    private final AtomicInteger catalogCalls = new AtomicInteger();
    private final List<String> memberCalls = new CopyOnWriteArrayList<>();
    private final AtomicReference<RuntimeException> catalogFailure = new AtomicReference<>();
    private final AtomicReference<IndexComposition.Status> served = new AtomicReference<>(IndexComposition.Status.COMPLETE);
    private final List<Runnable> scheduled = new ArrayList<>();
    private final Executor manual = scheduled::add;
    private Instant clock = NOW;

    private final IndexCatalogPort catalogPort = progress -> {
        catalogCalls.incrementAndGet();
        if (catalogFailure.get() != null) throw catalogFailure.get();
        progress.report(1, 2, "Europa", 1);
        progress.report(2, 2, "Deutschland", 2);
        return new IndexCatalog(clock, "Comdirect", "", List.of(DAX, CAC));
    };
    private final IndexMembersPort membersPort = new IndexMembersPort() {
        @Override public IndexComposition collectMembers(MarketIndex index) {
            memberCalls.add(index.isin());
            boolean read = served.get() == IndexComposition.Status.COMPLETE;
            return new IndexComposition(index.isin(), index.name(), clock, served.get(), 1,
                    read ? List.of(new IndexMember("DE0007164600", "SAP", null, null, null)) : List.of(), "Comdirect", null);
        }

        @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
            return new IndexComposition.Change(from.indexIsin(), from.collectedAt(), to.collectedAt(), List.of(), List.of(), 1);
        }
    };
    private final IndexDirectory directory = new IndexDirectory(catalogPort, membersPort, store);

    private IndexAutoUpdate updates() {
        Clock fixed = new Clock() {
            @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(java.time.ZoneId zone) { return this; }
            @Override public Instant instant() { return clock; }
        };
        return new IndexAutoUpdate(directory, manual, fixed, IndexAutoUpdate.Freshness.DEFAULT);
    }

    private void runScheduled() {
        while (!scheduled.isEmpty()) scheduled.removeFirst().run();
    }

    @Test void firstOpenLoadsTheIndexListWithProgress() {
        IndexAutoUpdate updates = updates();
        List<IndexAutoUpdate.Status> seen = new CopyOnWriteArrayList<>();
        updates.observe(seen::add);
        updates.ensureCatalog();
        updates.ensureCatalog();
        runScheduled();
        assertEquals(1, catalogCalls.get(), "a second open while loading does not start a second collection");
        assertEquals(2, directory.catalog().indexes().size());
        assertTrue(seen.stream().anyMatch(status -> status.loading() && status.firstLoad() && status.total() == 2
                && status.message().contains("erstmals") && status.message().contains("Deutschland")), seen.toString());
        assertEquals(IndexAutoUpdate.Phase.IDLE, updates.status().phase());
    }

    @Test void freshDataIsNotCollectedAgainButOldDataIs() {
        store.saveCatalog(new IndexCatalog(NOW.minus(Duration.ofDays(2)), "Comdirect", "", List.of(DAX, CAC)));
        IndexAutoUpdate updates = updates();
        updates.ensureCatalog();
        assertTrue(scheduled.isEmpty(), "two days old is fresh");
        clock = NOW.plus(Duration.ofDays(6));
        List<IndexAutoUpdate.Status> seen = new CopyOnWriteArrayList<>();
        updates.observe(seen::add);
        updates.ensureCatalog();
        runScheduled();
        assertEquals(1, catalogCalls.get());
        assertTrue(seen.stream().anyMatch(status -> status.loading() && !status.firstLoad() && status.message().contains("Hintergrund")));
    }

    @Test void membersLoadWhenAnIndexIsShownAndTheShownOneGoesFirst() {
        store.saveCatalog(new IndexCatalog(NOW, "Comdirect", "", List.of(DAX, CAC)));
        IndexAutoUpdate updates = updates();
        updates.ensureMembers(List.of(CAC.isin()));
        updates.ensureMembers(DAX.isin());
        assertTrue(updates.pending(DAX.isin()));
        assertTrue(updates.pending(CAC.isin()));
        runScheduled();
        assertEquals(List.of(CAC.isin(), DAX.isin()), memberCalls, "the first queued item already runs; the shown one follows next");
        assertFalse(updates.needsMembers(DAX.isin()));
        updates.ensureMembers(DAX.isin());
        assertTrue(scheduled.isEmpty(), "fresh members are not fetched again");
        clock = NOW.plus(Duration.ofDays(8));
        assertTrue(updates.needsMembers(DAX.isin()), "a week later they count as old");
    }

    @Test void failuresAreExplainedAndNotRetriedAtOnce() {
        catalogFailure.set(new IllegalStateException("page.goto: net::ERR_NAME_NOT_RESOLVED at https://www.comdirect.de/"));
        IndexAutoUpdate updates = updates();
        updates.ensureCatalog();
        runScheduled();
        assertEquals(IndexAutoUpdate.Phase.FAILED, updates.status().phase());
        assertTrue(updates.status().message().contains("nicht erreichbar"), updates.status().message());
        updates.ensureCatalog();
        assertTrue(scheduled.isEmpty(), "no automatic retry within the waiting time");
        catalogFailure.set(null);
        updates.refreshNow(null);
        runScheduled();
        assertEquals(2, catalogCalls.get(), "a manual refresh always runs");
        assertEquals(IndexAutoUpdate.Phase.IDLE, updates.status().phase());
        clock = NOW.plus(Duration.ofMinutes(20));
        assertFalse(directory.catalog().isEmpty());
    }

    private void stored(MarketIndex index, IndexComposition.Status status, Duration age) {
        store.appendComposition(new IndexComposition(index.isin(), index.name(), NOW.minus(age), status, 1,
                status == IndexComposition.Status.COMPLETE ? List.of(new IndexMember("DE0007164600", "SAP", null, null, null)) : List.of(),
                "Comdirect", null));
    }

    @Test void oldListsRenewThemselvesOneByOneWithoutAWord() {
        store.saveCatalog(new IndexCatalog(NOW.minus(Duration.ofDays(8)), "Comdirect", "", List.of(DAX, CAC)));
        stored(DAX, IndexComposition.Status.COMPLETE, Duration.ofDays(9));
        stored(CAC, IndexComposition.Status.COMPLETE, Duration.ofDays(20));
        IndexAutoUpdate updates = updates();
        List<IndexAutoUpdate.Status> seen = new CopyOnWriteArrayList<>();
        updates.observe(seen::add);
        List<Duration> pauses = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            pauses.add(updates.renewOne(List.of(DAX.isin())));
            runScheduled();
        }
        assertEquals(1, catalogCalls.get(), "the list of the indexes was old too, and it comes first");
        assertEquals(List.of(DAX.isin(), CAC.isin()), memberCalls, "the index that is needed goes before the one that is older");
        assertEquals(List.of(Duration.ofMinutes(1), Duration.ofMinutes(1), Duration.ofMinutes(1), Duration.ofHours(1)), pauses);
        assertEquals(List.of(IndexAutoUpdate.Status.IDLE), seen, "nobody waits for it, so nothing is said");
        clock = NOW.plus(Duration.ofDays(8));
        updates.renewOne(List.of());
        runScheduled();
        assertEquals(2, catalogCalls.get(), "a week later it starts again");
    }

    @Test void aListIsAskedForAgainAccordingToTheLastAnswer() {
        store.saveCatalog(new IndexCatalog(NOW, "Comdirect", "", List.of(DAX, CAC)));
        stored(DAX, IndexComposition.Status.ERROR, Duration.ofDays(2));
        stored(CAC, IndexComposition.Status.UNAVAILABLE, Duration.ofDays(12));
        IndexAutoUpdate updates = updates();
        updates.renewOne(List.of());
        runScheduled();
        updates.renewOne(List.of());
        runScheduled();
        assertEquals(List.of(DAX.isin()), memberCalls, "a failure is tried again the next day, an index without a list a month later");
    }

    @Test void whileTheProviderDoesNotAnswerTheBreaksGrow() {
        store.saveCatalog(new IndexCatalog(NOW, "Comdirect", "", List.of(DAX, CAC)));
        served.set(IndexComposition.Status.ERROR);
        IndexAutoUpdate updates = updates();
        updates.renewOne(List.of());
        runScheduled();
        assertEquals(Duration.ofMinutes(15), updates.renewOne(List.of()));
        updates.renewOne(List.of());
        runScheduled();
        assertEquals(Duration.ofMinutes(30), updates.renewOne(List.of()));
        assertEquals(2, memberCalls.size(), "during a break nothing is asked");
        assertEquals(IndexAutoUpdate.Phase.IDLE, updates.status().phase(), "a failure nobody waited for is no message");
        served.set(IndexComposition.Status.COMPLETE);
        clock = NOW.plus(Duration.ofDays(2));
        updates.renewOne(List.of());
        runScheduled();
        assertEquals(Duration.ofMinutes(1), updates.renewOne(List.of()));
    }

    @Test void whatTheUserOpensGoesBeforeTheRenewal() {
        store.saveCatalog(new IndexCatalog(NOW, "Comdirect", "", List.of(DAX, CAC)));
        IndexAutoUpdate updates = updates();
        List<String> seen = new CopyOnWriteArrayList<>();
        updates.observe(status -> seen.add(status.message()));
        updates.renewOne(List.of(DAX.isin()));
        updates.ensureMembers(CAC.isin());
        assertEquals(Duration.ofMinutes(1), updates.renewOne(List.of()), "one after the other");
        runScheduled();
        assertEquals(List.of(DAX.isin(), CAC.isin()), memberCalls);
        assertTrue(seen.stream().anyMatch(message -> message.contains("CAC 40")), seen.toString());
        assertTrue(seen.stream().noneMatch(message -> message.contains("DAX")), seen.toString());
    }

    @Test void technicalMessagesBecomePlainGerman() {
        assertTrue(IndexAutoUpdate.describe("Chromium distribution 'msedge' is not found").contains("Microsoft Edge"));
        assertTrue(IndexAutoUpdate.describe("Chromium distribution 'chrome' is not found").contains("Google Chrome"));
        assertTrue(IndexAutoUpdate.describe("Only 2 index entries were found across all Comdirect filters").contains("Seite"));
        assertTrue(IndexAutoUpdate.describe("Timeout 45000ms exceeded.").contains("nicht erreichbar"));
        assertEquals("Die Comdirect-Daten konnten nicht gelesen werden.", IndexAutoUpdate.describe(null));
    }

    private static final class MemoryStore implements IndexDataStore {
        private IndexCatalog catalog;
        private final Map<String, List<IndexComposition>> history = new HashMap<>();

        @Override public synchronized Optional<IndexCatalog> loadCatalog() { return Optional.ofNullable(catalog); }
        @Override public synchronized void saveCatalog(IndexCatalog value) { catalog = value; }
        @Override public synchronized Optional<IndexComposition> latestComposition(String isin) {
            return compositionHistory(isin).stream().findFirst();
        }
        @Override public synchronized List<IndexComposition> compositionHistory(String isin) {
            return List.copyOf(history.getOrDefault(isin, List.of()));
        }
        @Override public synchronized void appendComposition(IndexComposition composition) {
            history.computeIfAbsent(composition.indexIsin(), ignored -> new ArrayList<>()).add(0, composition);
        }
    }
}
