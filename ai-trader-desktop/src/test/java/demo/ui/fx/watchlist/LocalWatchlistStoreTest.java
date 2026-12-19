package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class LocalWatchlistStoreTest {
    @TempDir Path temp;

    @Test void savesMultipleListsAndPreservesUnknownFactorAndOrdering() {
        LocalWatchlistStore store = new LocalWatchlistStore(temp.resolve("watchlists.xml"));
        Listing first = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "Test", "EUR", null);
        Listing second = new Listing(new ListingId("OTHER.TEST"), "OTHER", "TEST", "Test", "EUR", null);
        Watchlist list = new Watchlist("a", "Meine Liste", Arrays.asList(
                new WatchlistEntry("A", first), new WatchlistEntry("B", second)));
        assertThrows(IllegalArgumentException.class, () -> list.add(new WatchlistEntry("Duplikat", first)));
        Watchlist moved = list.move(0, 1).rename("Umbenannt");
        store.save(Arrays.asList(moved, new Watchlist("b", "Leer", Collections.emptyList())));
        List<Watchlist> loaded = store.load();
        assertEquals(2, loaded.size());
        assertEquals("Umbenannt", loaded.get(0).name());
        assertEquals("OTHER.TEST", loaded.get(0).entries().get(0).listing().id().value());
        assertNull(loaded.get(0).entries().get(1).listing().priceFactor());
        assertTrue(loaded.get(1).entries().isEmpty());
        assertEquals(2, list.entries().size());
        assertEquals(1, list.remove(first.id()).entries().size());
    }

    @Test void keepsGroupsAndIdentifiers() {
        LocalWatchlistStore store = new LocalWatchlistStore(temp.resolve("watchlists.xml"));
        Listing listing = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
        Listing plain = new Listing(new ListingId("OTHER.ETR"), "OTHER", "ETR", "Xetra", "EUR", null);
        store.save(List.of(new Watchlist("a", "Liste", List.of(
                new WatchlistEntry("SAP SE", listing, "DAX", "DE0007164600", "716460"),
                new WatchlistEntry("Other", plain)))));
        Watchlist loaded = store.load().get(0);
        WatchlistEntry sap = loaded.entries().get(0);
        assertEquals("DAX", sap.group());
        assertEquals("DE0007164600", sap.isin());
        assertEquals("716460", sap.wkn());
        assertFalse(loaded.entries().get(1).grouped());
        assertEquals(List.of("DAX"), loaded.groups());
    }
}
