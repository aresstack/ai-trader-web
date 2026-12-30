package demo.ui.fx.watchlist;

import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What was removed comes back to its old place, whatever has happened to the list in between. */
class WatchEditsTest {
    private static final List<WatchlistEntry> BEFORE = Stream.of("A", "B", "C", "D").map(name -> Rows.entry(name, "")).toList();

    private static Watchlist list(String... names) {
        return new Watchlist("w", "Liste", Stream.of(names).map(name -> Rows.entry(name, "")).toList());
    }

    private static List<String> names(Watchlist list) {
        return list.entries().stream().map(WatchlistEntry::instrumentName).toList();
    }

    @Test void removedEntriesReturnToTheirPlaces() {
        assertEquals(List.of("A", "B", "C", "D"), names(WatchEdits.back(list("A", "D"), BEFORE, List.of(Rows.id("B"), Rows.id("C")))));
        assertEquals(List.of("A", "B", "C", "D"), names(WatchEdits.back(list("B", "C", "D"), BEFORE, List.of(Rows.id("A")))));
        assertEquals(List.of("A", "B", "C", "D"), names(WatchEdits.back(list(), BEFORE, BEFORE.stream().map(entry -> entry.listing().id()).toList())));
    }

    @Test void whatWasAddedOrMovedMeanwhileStays() {
        assertEquals(List.of("X", "A", "B", "D"), names(WatchEdits.back(list("X", "A", "D"), BEFORE, List.of(Rows.id("B")))));
        List<WatchlistEntry> turned = new ArrayList<>(list("A", "C", "D").entries());
        Collections.reverse(turned);
        assertEquals(List.of("D", "C", "A", "B"), names(WatchEdits.back(list().withEntries(turned), BEFORE, List.of(Rows.id("B")))), "behind its old neighbour");
        assertEquals(List.of("A", "B", "C", "D"), names(WatchEdits.back(list("A", "B", "C", "D"), BEFORE, List.of(Rows.id("B")))), "never twice");
    }
}
