package com.aresstack.aitrader.application;

import com.aresstack.aitrader.application.port.IndexDataStore;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.IndexMember;
import com.aresstack.aitrader.domain.MarketIndex;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** What the program holds for the members of an index, whatever the last reading brought. */
class IndexDirectoryTest {
    private static final String INDEX = "DE0008469008";
    private static final Instant MONDAY = Instant.parse("2026-12-07T08:00:00Z");

    private final List<IndexComposition> newestFirst = new ArrayList<>();
    private final IndexDirectory directory = new IndexDirectory(progress -> IndexCatalog.empty(), new IndexMembersPort() {
        @Override public IndexComposition collectMembers(MarketIndex index) { throw new IllegalStateException("unused"); }
        @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) { throw new IllegalStateException("unused"); }
    }, new IndexDataStore() {
        @Override public Optional<IndexCatalog> loadCatalog() { return Optional.empty(); }
        @Override public void saveCatalog(IndexCatalog catalog) { }
        @Override public Optional<IndexComposition> latestComposition(String isin) { return newestFirst.stream().findFirst(); }
        @Override public List<IndexComposition> compositionHistory(String isin) { return List.copyOf(newestFirst); }
        @Override public void appendComposition(IndexComposition composition) { newestFirst.addFirst(composition); }
    });

    private static IndexComposition list(int week, IndexComposition.Status status, Integer expected, int members) {
        return new IndexComposition(INDEX, "DAX", MONDAY.plus(Duration.ofDays(7L * week)), status, expected,
                IntStream.range(0, members).mapToObj(i -> new IndexMember("DE%010d".formatted(i), "Firma " + i, null, null, null)).toList(), "", null);
    }

    @Test void aFailedReadingDoesNotHideTheListFromBefore() {
        assertTrue(directory.composition(INDEX).isEmpty());
        IndexComposition good = list(0, IndexComposition.Status.COMPLETE, 40, 40);
        newestFirst.addFirst(good);
        for (IndexComposition worse : List.of(list(1, IndexComposition.Status.ERROR, 40, 0), list(2, IndexComposition.Status.UNAVAILABLE, 40, 0),
                list(3, IndexComposition.Status.PARTIAL, 40, 12))) {
            newestFirst.addFirst(worse);
            assertSame(good, directory.composition(INDEX).orElseThrow(), worse.status().name());
            assertSame(worse, directory.lastReading(INDEX).orElseThrow(), "how old the knowledge is, the last reading says");
        }
    }

    @Test void aNewListCountsAlsoWhenItIsAFewSharesShorter() {
        newestFirst.addFirst(list(0, IndexComposition.Status.COMPLETE, 230, 229));
        IndexComposition nearly = list(1, IndexComposition.Status.PARTIAL, 230, 212);
        newestFirst.addFirst(nearly);
        assertSame(nearly, directory.composition(INDEX).orElseThrow());
        IndexComposition smaller = list(2, IndexComposition.Status.COMPLETE, 100, 100);
        newestFirst.addFirst(smaller);
        assertSame(smaller, directory.composition(INDEX).orElseThrow(), "a complete list is believed even when the index became much smaller");
    }

    @Test void moreMembersThanTheProviderCountsAreNoGap() {
        IndexComposition list = list(0, IndexComposition.Status.PARTIAL, 40, 50);
        assertTrue(list.complete(), "the count on the overview page is often older than the list");
        assertFalse(list.fragment());
        assertFalse(list(0, IndexComposition.Status.PARTIAL, 42, 39).complete());
        assertFalse(list(0, IndexComposition.Status.PARTIAL, 42, 39).fragment(), "a few shares without a page of their own are no gap worth a word");
        assertTrue(list(0, IndexComposition.Status.PARTIAL, 575, 4).fragment());
        assertFalse(list(0, IndexComposition.Status.PARTIAL, null, 4).fragment(), "without a count nobody can say so");
    }
}
