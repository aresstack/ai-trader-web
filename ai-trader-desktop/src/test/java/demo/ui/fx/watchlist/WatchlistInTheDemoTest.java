package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Watchlist;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.workspace.ActiveDesk;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.control.TreeTableView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** One look at the side column on a trading evening: which value needs attention, and why. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchlistInTheDemoTest {
    /** A Tuesday, a quarter to eight in Berlin: New York trades and one of the shares reports tonight. */
    private static final String EVENING = "2026-12-29T18:45:00Z";

    @TempDir Path home;
    private DemoDesk desk;

    @SuppressWarnings("unchecked")
    private ListView<WatchRow> lines() {
        return (ListView<WatchRow>) desk.stage().getScene().lookup("#watchlist-lines");
    }

    private List<String> names() throws Exception {
        return onFx(() -> lines().getItems().stream().map(WatchRow::toString).toList());
    }

    private WatchFooter footer() {
        return (WatchFooter) desk.stage().getScene().lookup(".watch-footer");
    }

    private Watchlist list(String name) {
        return desk.context().watchlists().all().stream().filter(each -> each.name().equals(name)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private void choose(String name) throws Exception {
        onFx(() -> {
            ComboBox<ListChoice> lists = (ComboBox<ListChoice>) desk.stage().getScene().lookup("#watchlist-choice");
            lists.setValue(lists.getItems().stream().filter(each -> each.name().equals(name)).findFirst().orElseThrow());
            return null;
        });
    }

    private void search(String words) throws Exception {
        onFx(() -> {
            WatchBar bar = (WatchBar) desk.stage().getScene().lookup("#watchlist-choice").getParent().getParent();
            bar.startSearching("");
            ((TextField) bar.lookup("#watchlist-search")).setText(words);
            return null;
        });
    }

    @Test void theSideColumnSaysWhatNeedsAttentionAndWhy() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home, EVENING)) {
            desk = opened;
            settled();
            assertTrue(onFx(() -> footer().text()).matches("\\d+ steigen, \\d+ fallen(, \\d+ unverändert)?, im Mittel [+−][\\d,]+ %"), onFx(() -> footer().text()));

            // An advisor reads the whole names, also where the column has no room for them.
            String read = desk.call("view_read", Map.of("panel", "watchlist"));
            assertTrue(read.contains("Demo Technologie AG"), read);
            assertTrue(read.contains("Zahlen über Erwartung"), read);
            assertTrue(read.contains("Reihenfolge = Wichtiges zuerst") && read.contains("Ansicht = Automatisch"), read);
            assertTrue(read.contains("im Mittel") && read.contains("Größter Gewinn Demo Turbo Long"), read);

            search("chemie");
            await("the search", () -> names().equals(List.of("Demo Chemie AG")));
            search("gibt es nicht");
            await("nothing found", () -> names().isEmpty());
            assertTrue(onFx(() -> desk.stage().getScene().getRoot().lookupAll(".label").stream().map(Label.class::cast).filter(Node::isVisible).map(Labeled::getText)
                    .anyMatch(text -> text != null && text.startsWith("Kein Wert dieser Liste passt zu"))));
            search("");
            await("all again", () -> names().size() > 10);

            aListWithGroups();
            whatIsRemovedCanBeTakenBack();
            theCardSaysMoreThanTheRow();
            theViewIsAChoice();
        }
    }

    /** Every value is known, and those that need attention stand first. */
    private void settled() throws Exception {
        await("figures of every value", () -> names().size() > 10 && onFx(() -> lines().getItems().stream().allMatch(row -> row.value().figures() != null)));
        await("the urgent ones first", () -> onFx(() -> {
            List<Boolean> urgent = lines().getItems().stream().map(row -> row.value().hint().filter(hint -> hint.attention()).isPresent()).toList();
            return urgent.getFirst() && urgent.lastIndexOf(true) == urgent.stream().filter(each -> each).count() - 1;
        }));
    }

    private void aListWithGroups() throws Exception {
        choose("Demo-US-Werte");
        await("the groups", () -> names().stream().filter(name -> name.matches(".+ \\(\\d+\\)")).count() >= 3);
        WatchRow head = onFx(() -> lines().getItems().stream().filter(row -> row.isHead() && !WatchSection.isUrgent(row)).findFirst().orElseThrow());
        assertTrue(members(head) > 0);
        onFx(() -> {
            click(cell(head));
            return null;
        });
        await("folded", () -> members(head) == 0);
        onFx(() -> {
            click(cell(head));
            return null;
        });
        await("open again", () -> members(head) > 0);
    }

    /** How many values stand below the title of a group. */
    private long members(WatchRow head) throws Exception {
        return onFx(() -> {
            List<WatchRow> rows = lines().getItems();
            int at = 0;
            while (at < rows.size() && !(rows.get(at).isHead() && rows.get(at).group().equals(head.group()))) at++;
            return rows.stream().skip(at + 1L).takeWhile(row -> !row.isHead()).count();
        });
    }

    private Node cell(WatchRow head) {
        return lines().lookupAll(".list-cell").stream().filter(node -> node instanceof javafx.scene.control.ListCell<?> cell && !cell.isEmpty()
                && cell.getItem() instanceof WatchRow row && row.isHead() && row.group().equals(head.group())).findFirst().orElseThrow();
    }

    private static void click(Node node) {
        javafx.geometry.Bounds place = node.localToScreen(node.getBoundsInLocal());
        for (var type : List.of(javafx.scene.input.MouseEvent.MOUSE_PRESSED, javafx.scene.input.MouseEvent.MOUSE_RELEASED, javafx.scene.input.MouseEvent.MOUSE_CLICKED)) {
            node.fireEvent(new javafx.scene.input.MouseEvent(type, 5, 5, place.getMinX() + 5, place.getMinY() + 5, javafx.scene.input.MouseButton.PRIMARY, 1,
                    false, false, false, false, true, false, false, true, false, true, null));
        }
    }

    private void whatIsRemovedCanBeTakenBack() throws Exception {
        choose("Demo-Werte");
        await("the first list", () -> names().contains("Demo Chemie AG"));
        List<String> before = list("Demo-Werte").entries().stream().map(entry -> entry.instrumentName()).toList();
        onFx(() -> {
            WatchRow row = lines().getItems().stream().filter(each -> each.toString().equals("Demo Chemie AG")).findFirst().orElseThrow();
            lines().getSelectionModel().clearSelection();
            lines().getSelectionModel().select(row);
            lines().fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.DELETE, false, false, false, false));
            return null;
        });
        await("removed", () -> !names().contains("Demo Chemie AG"));
        undo();
        await("back again", () -> names().contains("Demo Chemie AG"));
        assertEquals(before, list("Demo-Werte").entries().stream().map(entry -> entry.instrumentName()).toList(), "at its old place");

        String id = list("Demo-Werte").id();
        desk.services().find(ActiveDesk.class).orElseThrow().get().execute(new WorkspaceCommand.DeleteWatchlist(id));
        await("another list", () -> !names().contains("Demo Chemie AG"));
        undo();
        await("the list returns into its window", () -> names().contains("Demo Chemie AG"));
    }

    private void undo() {
        desk.services().find(ActiveDesk.class).orElseThrow().get().execute(new WorkspaceCommand.Undo());
    }

    /** The card for a value: its reasons in whole sentences, its range, its next date and since when it is watched. */
    private void theCardSaysMoreThanTheRow() throws Exception {
        String card = onFx(() -> {
            WatchModel model = new WatchModel(desk.context(), WatchDesk.of(desk.context()), List.of(), new WatchModel.Listener() {
                @Override public void valuesChanged() {
                }

                @Override public void trouble(String text) {
                }
            });
            try {
                WatchRow row = lines().getItems().stream().filter(each -> each.toString().equals("Demo Handel AG")).findFirst().orElseThrow();
                WatchPreview preview = new WatchPreview(lines(), WatchDesk.of(desk.context()), model, entry -> List.of("Demo-Index 12"));
                preview.fill(row);
                return preview.card().lookupAll(".label").stream().map(node -> ((Labeled) node).getText()).toList().toString();
            } finally {
                model.close();
            }
        });
        for (String part : List.of("Demo Handel AG", "WKN DEMOH1", "52 Wochen", "Vier Wochen", "Quartalszahlen am 5. Januar", "Demo-Index 12")) {
            assertTrue(card.contains(part), part + " in " + card);
        }
        assertTrue(card.matches("(?s).*Seit \\d+\\. [A-Zä-ü][a-zä-ü]+, [+−][\\d,]+ %.*"), card);
    }

    /** A lesson or an advisor finds the choices by their names, and the rows survive the change of the view. */
    private void theViewIsAChoice() throws Exception {
        settled();
        WatchRow row = onFx(() -> lines().getItems().getFirst());
        desk.call("view_set", Map.of("panel", "watchlist", "setting", "Ansicht", "value", "Tabelle"));
        await("the table", () -> onFx(() -> desk.stage().getScene().lookup("#watchlist-entries") instanceof TreeTableView<?> table && table.getExpandedItemCount() > 10
                && table.getRoot().getChildren().stream().anyMatch(item -> item.getValue() == row)));
        String read = desk.call("view_read", Map.of("panel", "watchlist"));
        assertTrue(read.contains("Ansicht = Tabelle") && read.contains("Name | ") && read.contains("Kurs"), read);
        desk.call("view_set", Map.of("panel", "watchlist", "setting", "Ansicht", "value", "Automatisch"));
        await("lines again", () -> onFx(() -> lines() != null && lines().getItems().contains(row)));
    }
}
