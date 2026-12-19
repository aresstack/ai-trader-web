package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.IndexWatchlistLink;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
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

    @Test void keepsIndexLinkAndMemberIsinAndLoadsFilesWithoutThem() throws Exception {
        LocalWatchlistStore store = new LocalWatchlistStore(temp.resolve("watchlists.xml"));
        Listing sap = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
        IndexWatchlistLink link = new IndexWatchlistLink("DE0008469008", "DAX",
                Instant.parse("2026-12-19T08:00:00Z"), Instant.parse("2026-12-19T08:05:00Z"));
        store.save(List.of(new Watchlist("dax", "DAX", List.of(new WatchlistEntry("SAP", sap, "DE0007164600")), link),
                new Watchlist("manual", "Meine Watchlist", List.of(new WatchlistEntry("SAP", sap)))));
        List<Watchlist> loaded = store.load();
        assertEquals(link, loaded.get(0).index().orElseThrow());
        assertEquals("DE0007164600", loaded.get(0).entries().get(0).isin());
        assertTrue(loaded.get(1).index().isEmpty());
        assertEquals("", loaded.get(1).entries().get(0).isin());
        assertEquals(link, loaded.get(0).rename("Leitindex").move(0, 0).index().orElseThrow());

        // A file from before index watchlists: no index keys, no ISINs.
        Path legacy = temp.resolve("legacy.xml");
        Files.writeString(legacy, """
                <?xml version="1.0" encoding="UTF-8" standalone="no"?>
                <!DOCTYPE properties SYSTEM "http://java.sun.com/dtd/properties.dtd">
                <properties>
                <entry key="lists">1</entry>
                <entry key="list.0.id">x</entry>
                <entry key="list.0.name">Alt</entry>
                <entry key="list.0.entries">1</entry>
                <entry key="list.0.entry.0.name">SAP</entry>
                <entry key="list.0.entry.0.listing">SAP.ETR</entry>
                <entry key="list.0.entry.0.instrument">SAP</entry>
                <entry key="list.0.entry.0.exchange">ETR</entry>
                </properties>
                """);
        Watchlist old = new LocalWatchlistStore(legacy).load().get(0);
        assertTrue(old.index().isEmpty());
        assertEquals("", old.entries().get(0).isin());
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
