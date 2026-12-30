package com.aresstack.aitrader.adapter.local.watchlist;

import com.aresstack.aitrader.adapter.local.VersionedJsonFile;
import com.aresstack.aitrader.application.watchlist.WishPrice;
import com.aresstack.aitrader.application.watchlist.smart.EntryFinder;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.fasterxml.jackson.databind.node.ArrayNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonWatchMemoryTest {
    private static final Instant NOW = Instant.parse("2026-12-16T17:30:00Z");

    @TempDir Path folder;

    private static WatchlistEntry entry(String letter) {
        return new WatchlistEntry("Demo " + letter, new Listing(new ListingId(letter + ".NNM"), "id-" + letter, "NNM", "Nasdaq", "USD", new BigDecimal("1")),
                "Chips", "XX000000000" + letter, "DEMO0" + letter);
    }

    private static void same(WatchlistEntry expected, WatchlistEntry read) {
        assertEquals(expected.instrumentName(), read.instrumentName());
        assertEquals(expected.listing(), read.listing());
        assertEquals(expected.isin(), read.isin());
        assertEquals(expected.wkn(), read.wkn());
        assertEquals("", read.group(), "the group belongs to a list, not to the security");
    }

    @Test void theValuesLookedAtLastComeBackInTheirOrder() {
        Path file = folder.resolve("watchlist/recent.json");
        assertEquals(List.of(), JsonWatchMemory.recent(file).load());
        JsonWatchMemory.recent(file).save(List.of(entry("B"), entry("A")));
        List<WatchlistEntry> read = JsonWatchMemory.recent(file).load();
        assertEquals(2, read.size());
        same(entry("B"), read.getFirst());
        same(entry("A"), read.getLast());
    }

    @Test void whatTheBrokerSaidComesBackWithItsAge() {
        Path file = folder.resolve("found.json");
        JsonWatchMemory.found(file).save(Map.of("XX000000000A", new EntryFinder.Found(entry("A"), NOW)));
        EntryFinder.Found read = JsonWatchMemory.found(file).load().get("XX000000000A");
        assertEquals(NOW, read.at());
        same(entry("A"), read.entry());
    }

    @Test void hiddenListsStayHidden() {
        Path file = folder.resolve("lists.json");
        assertEquals(Set.of(), JsonWatchMemory.hidden(file).load());
        JsonWatchMemory.hidden(file).save(Set.of("auto:movers", "auto:ideas"));
        assertEquals(Set.of("auto:movers", "auto:ideas"), JsonWatchMemory.hidden(file).load());
    }

    @Test void theStandardListIsKeptAndCanBeTakenBack() {
        Path file = folder.resolve("standard.json");
        assertEquals(Optional.empty(), JsonWatchMemory.standard(file).load());
        JsonWatchMemory.standard(file).save(Optional.of("list-7"));
        assertEquals(Optional.of("list-7"), JsonWatchMemory.standard(file).load());
        JsonWatchMemory.standard(file).save(Optional.empty());
        assertEquals(Optional.empty(), JsonWatchMemory.standard(file).load());
    }

    @Test void aWishComesBackWithTheMomentItWasNotedDownAt() {
        Path file = folder.resolve("wishes.json");
        assertEquals(List.of(), JsonWatchMemory.wishes(file).load());
        List<WishPrice> wishes = List.of(new WishPrice("XX000000000A", "Demo A", new BigDecimal("38.50"), "EUR", new BigDecimal("41.9"), NOW),
                new WishPrice("DEMO0B", "Demo B", new BigDecimal("1.2345"), "USD", null, NOW));
        JsonWatchMemory.wishes(file).save(wishes);
        assertEquals(wishes, JsonWatchMemory.wishes(file).load());
    }

    @Test void oneDamagedEntryIsLeftOut() {
        Path file = folder.resolve("recent.json");
        ArrayNode data = VersionedJsonFile.mapper().createArrayNode();
        data.addObject().put("name", "without a venue");
        data.addObject().put("listing", "nonsense");
        data.addObject().put("key", "XX000000000A").put("price", "-1").put("set", NOW.toString());
        new VersionedJsonFile(file, 1, "1.0.0", null).write(data);
        assertTrue(JsonWatchMemory.recent(file).load().isEmpty());
        assertTrue(JsonWatchMemory.wishes(file).load().isEmpty());
    }
}
