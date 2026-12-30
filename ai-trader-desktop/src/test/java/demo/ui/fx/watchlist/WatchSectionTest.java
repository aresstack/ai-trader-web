package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.watchlist.WatchHint;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Which rows stand where: what is urgent comes first, and the user's own order is what every other order falls back to. */
class WatchSectionTest {
    private static final WatchlistSettings URGENT = WatchOrder.URGENT.in(WatchlistSettings.defaults());

    private static List<String> order(List<WatchRow> rows, WatchOrder order, String words) {
        return WatchSection.of(rows, order.in(WatchlistSettings.defaults()), WatchSection.matching(words)).stream()
                .flatMap(section -> section.rows().stream()).map(row -> row.entry().instrumentName()).toList();
    }

    @Test void aListWithoutGroupsIsOneSectionWithTheUrgentOnesFirst() {
        List<WatchRow> rows = List.of(Rows.row("Chemie", "", "100", "100"), Rows.row("Bank", "", "103", "100", WatchHint.KNOW, "im Depot"),
                Rows.row("Auto", "", "90", "100", WatchHint.TODAY + 6, "Zahlen heute Abend"), Rows.row("Pharma", "", "99", "100", WatchHint.ACT, "Alarm ausgelöst"));
        assertEquals(List.of("Pharma", "Auto", "Chemie", "Bank"), order(rows, WatchOrder.URGENT, ""), "what is only good to know keeps its place");
        assertEquals(List.of("Chemie", "Bank", "Auto", "Pharma"), order(rows, WatchOrder.OWN, ""));
        assertEquals(List.of("Auto", "Bank", "Pharma", "Chemie"), order(rows, WatchOrder.MOVE, ""), "ten down is more than three up");
        assertEquals(List.of("Auto", "Bank", "Chemie", "Pharma"), order(rows, WatchOrder.NAME, ""));
        List<WatchSection> sections = WatchSection.of(rows, URGENT, row -> true);
        assertEquals(1, sections.size());
        assertNull(sections.getFirst().head());
        assertFalse(sections.getFirst().folds());
    }

    @Test void inAListWithGroupsTheUrgentOnesStandAboveThem() {
        List<WatchRow> rows = List.of(Rows.row("Chemie", "DAX", "100", "100"), Rows.row("Bank", "USA", "103", "100"),
                Rows.row("Auto", "DAX", "90", "100", WatchHint.TODAY + 6, "Zahlen heute Abend"), Rows.row("Pharma", "", "99", "100"));
        List<WatchSection> sections = WatchSection.of(rows, URGENT, row -> true);
        assertEquals(List.of("Heute wichtig (1)", "DAX (1)", "USA (1)", "Ohne Gruppe (1)"), sections.stream().map(section -> section.head().headline()).toList());
        assertFalse(sections.getFirst().folds(), "what is urgent cannot be hidden by folding");
        assertTrue(sections.get(1).folds());
        assertEquals("Auto", sections.getFirst().rows().getFirst().entry().instrumentName());

        List<WatchSection> own = WatchSection.of(rows, WatchOrder.OWN.in(WatchlistSettings.defaults()), row -> true);
        assertEquals(List.of("DAX (2)", "USA (1)", "Ohne Gruppe (1)"), own.stream().map(section -> section.head().headline()).toList());
    }

    @Test void onlyTheFirstRowsOfAllSectionsAreKept() {
        List<WatchRow> rows = List.of(Rows.row("Chemie", "DAX", "100", "100"), Rows.row("Auto", "DAX", "90", "100"), Rows.row("Bank", "USA", "103", "100"));
        List<WatchSection> all = WatchSection.of(rows, WatchOrder.OWN.in(WatchlistSettings.defaults()), row -> true);
        assertEquals(List.of("DAX (2)", "USA (1)"), WatchSection.first(all, 3).stream().map(section -> section.head().headline()).toList());
        assertEquals(List.of("DAX (2)"), WatchSection.first(all, 2).stream().map(section -> section.head().headline()).toList());
        assertEquals(List.of("DAX (1)"), WatchSection.first(all, 1).stream().map(section -> section.head().headline()).toList(), "the title counts what is shown");
        List<WatchRow> plain = List.of(Rows.row("Chemie", "", "100", "100"), Rows.row("Auto", "", "90", "100"));
        List<WatchSection> first = WatchSection.first(WatchSection.of(plain, WatchOrder.MOVE.in(WatchlistSettings.defaults()), row -> true), 1);
        assertEquals("Auto", first.getFirst().rows().getFirst().entry().instrumentName(), "the one that moves most");
        assertEquals(1, first.getFirst().rows().size());
    }

    @Test void theSearchFindsNamesGroupsAndHints() {
        List<WatchRow> rows = List.of(Rows.row("Demo Chemie AG", "DAX", "100", "100"), Rows.row("Demo Bank AG", "", "103", "100"),
                Rows.row("Demo Auto AG", "", "90", "100", WatchHint.TODAY + 6, "Zahlen heute Abend"));
        assertEquals(List.of("Demo Chemie AG"), order(rows, WatchOrder.OWN, "dax"));
        assertEquals(List.of("Demo Auto AG"), order(rows, WatchOrder.OWN, "zahlen"));
        assertEquals(List.of("Demo Bank AG"), order(rows, WatchOrder.OWN, "  bank   demo "), "every word counts, their order does not");
        assertEquals(List.of(), order(rows, WatchOrder.OWN, "bank zahlen"));
        assertEquals(3, order(rows, WatchOrder.OWN, "   ").size());
        assertEquals(List.of(), WatchSection.of(rows, URGENT, WatchSection.matching("gibt es nicht")), "no empty groups");
    }

    @Test void whatTheUserHasWrittenIsFoundAndHisNearestWishStandsFirst() {
        List<WatchRow> rows = List.of(Rows.row("Chemie", "", "100", "100"), Rows.noted(Rows.row("Bank", "", "100", "100"), "Erst nach den Zahlen", "80"),
                Rows.noted(Rows.row("Auto", "", "100", "100"), "", "95"), Rows.noted(Rows.row("Pharma", "", "100", "100"), "Zu teuer", null));
        assertEquals(List.of("Bank"), order(rows, WatchOrder.OWN, "nach zahlen"));
        assertEquals(List.of("Pharma"), order(rows, WatchOrder.OWN, "TEUER"));
        assertEquals(List.of("Auto", "Bank", "Chemie", "Pharma"), order(rows, WatchOrder.WISH, ""), "whoever has none keeps his place below");
    }
}
