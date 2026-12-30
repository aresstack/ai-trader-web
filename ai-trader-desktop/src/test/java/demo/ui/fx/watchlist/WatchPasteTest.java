package demo.ui.fx.watchlist;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.WatchlistSettings.View;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Watchlist;
import com.aresstack.aitrader.domain.WatchlistEntry;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A copied list, a file and a single number go on a watchlist, with real keys and the real clipboard. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class WatchPasteTest {
    private static final String ID = "mine";

    @TempDir Path home;
    @TempDir Path elsewhere;
    private DemoDesk desk;
    private Robot robot;
    private Stage stage;
    private WatchWindow window;
    private List<WatchlistEntry> values;

    @Test void manyValuesJoinInOneStep() throws Exception {
        try (DemoDesk opened = DemoDesk.open(home)) {
            desk = opened;
            values = desk.context().watchlists().all().getFirst().entries().stream().limit(4).toList();
            robot = onFx(Robot::new);
            open();
            severalAreShownFirst();
            theyLeaveTogether();
            oneAloneIsLookedUpAtOnce();
            severalInTheEmptyRow();
            aFileBecomesAList();
            copiedRowsGoToAnotherList();
            whatIsNoValue();
        }
    }

    /** The preview says what was found; what was not is corrected right there. */
    private void severalAreShownFirst() throws Exception {
        put(List.of(values.get(0), values.get(1)));
        copy("1. Arvenix Systems 405,53 $\n2. Gibt es nicht AG\n3. " + name(1) + "\n4. Lumoptic Devices");
        keys(KeyCode.V);
        await("the preview", () -> onFx(() -> dialog() != null && status().equals("2 von 4 kommen auf die Liste.")));
        assertEquals(List.of("Arvenix Systems", "Gibt es nicht AG", name(1), "Lumoptic Devices"), onFx(this::lines));
        assertEquals(List.of(true, false, false, true), onFx(this::ticks));
        assertEquals("steht schon drauf", onFx(() -> written(2)));
        assertEquals("nicht gefunden", onFx(() -> written(1)));

        TextField unknown = onFx(() -> (TextField) line(1).lookup(".text-field"));
        onFx(() -> {
            unknown.requestFocus();
            unknown.selectAll();
            return null;
        });
        type("pixelmoor");
        press(KeyCode.ENTER);
        await("the right one is found", () -> onFx(() -> status().equals("3 von 4 kommen auf die Liste.")));
        onFx(() -> {
            ((CheckBox) line(3).lookup(".check-box")).fire();
            return null;
        });
        assertEquals("2 von 4 kommen auf die Liste.", onFx(this::status), "one that is not wanted stays out");
        take();
        assertEquals(List.of(name(0), name(1), "Arvenix Systems", "Pixelmoor Semiconductor"), names(ID));
        await("they are marked", () -> onFx(this::marked).equals(List.of("Arvenix Systems", "Pixelmoor Semiconductor")));
    }

    private void theyLeaveTogether() throws Exception {
        await("the way back is offered", () -> onFx(() -> desk.stage().getScene().lookup("#undo-hint") != null));
        desk.run(new WorkspaceCommand.Undo());
        assertEquals(List.of(name(0), name(1)), names(ID));
    }

    private void oneAloneIsLookedUpAtOnce() throws Exception {
        copy("DMPXMR");
        rows();
        keys(KeyCode.V);
        await("it is on the list", () -> names(ID).equals(List.of(name(0), name(1), "Pixelmoor Semiconductor")));
        assertNull(onFx(WatchPasteTest::dialog), "one value needs no preview");
        press(KeyCode.ESCAPE);
    }

    private void severalInTheEmptyRow() throws Exception {
        copy("Arvenix Systems, Streamlark");
        onFx(() -> {
            window.node().lookup("#watchlist-add").requestFocus();
            return null;
        });
        keys(KeyCode.V);
        await("the preview", () -> onFx(() -> dialog() != null && status().equals("Alle 2 kommen auf die Liste.")));
        assertEquals("", onFx(() -> ((TextField) window.node().lookup("#watchlist-add")).getText()));
        press(KeyCode.ESCAPE);
        await("nothing has happened", () -> onFx(() -> dialog() == null));
        assertEquals(3, names(ID).size());

        copy("Streamlark");
        keys(KeyCode.V);
        await("one value is text", () -> onFx(() -> ((TextField) window.node().lookup("#watchlist-add")).getText()).equals("Streamlark"));
        press(KeyCode.ESCAPE);
    }

    /** With its name and its groups; the window shows it afterwards. */
    private void aFileBecomesAList() throws Exception {
        Path file = Files.writeString(elsewhere.resolve("Meine Chips.csv"), """
                Name;WKN;Gruppe
                Pixelmoor Semiconductor;DMPXMR;Chips
                Lumoptic Devices;DMLMOD;Chips
                Streamlark;DMSTLK;Medien
                """);
        onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putFiles(List.of(file.toFile()));
            return Clipboard.getSystemClipboard().setContent(content);
        });
        rows();
        keys(KeyCode.V);
        await("the preview", () -> onFx(() -> dialog() != null && status().equals("2 von 3 kommen auf die Liste.")));
        assertEquals(List.of("Chips", "Medien"), onFx(() -> texts(".pasted-head")));
        onFx(() -> {
            ComboBox<?> lists = (ComboBox<?>) dialog().lookup("#pasted-list");
            lists.getSelectionModel().selectLast();
            return null;
        });
        assertEquals("Meine Chips", onFx(() -> ((TextField) dialog().lookup("#pasted-list-name")).getText()));
        assertEquals("Alle 3 kommen auf die Liste.", onFx(this::status), "nothing stands on a new list yet");
        take();
        await("the window shows it", () -> onFx(() -> ((ComboBox<?>) window.node().lookup("#watchlist-choice")).getValue() instanceof ListChoice shown && shown.name().equals("Meine Chips")));
        Watchlist made = desk.context().watchlists().all().stream().filter(list -> list.name().equals("Meine Chips")).findFirst().orElseThrow();
        assertEquals(List.of("Chips", "Chips", "Medien"), made.entries().stream().map(WatchlistEntry::group).toList());
    }

    private void copiedRowsGoToAnotherList() throws Exception {
        await("the new ones are marked", () -> onFx(() -> marked().size()) == 3);
        rows();
        keys(KeyCode.C);
        assertEquals(List.of("Pixelmoor Semiconductor", "Lumoptic Devices", "Streamlark"),
                onFx(() -> Clipboard.getSystemClipboard().getString()).lines().map(line -> line.split("\t")[0]).toList());
        onFx(() -> {
            window.applySettings(window.settings().withWatchlist(ID));
            return null;
        });
        await("the other list", () -> onFx(() -> cell(name(0)) != null));
        rows();
        keys(KeyCode.V);
        await("the preview", () -> onFx(() -> dialog() != null && status().equals("2 von 3 kommen auf die Liste.")));
        take();
        assertEquals(List.of(name(0), name(1), "Pixelmoor Semiconductor", "Lumoptic Devices", "Streamlark"), names(ID));
    }

    private void whatIsNoValue() throws Exception {
        copy("12,50 €");
        rows();
        keys(KeyCode.V);
        await("it is said", () -> onFx(() -> ((WatchFooter) window.node().lookup(".watch-footer")).text()).equals("Darin steht kein Name, keine WKN und keine ISIN."));
        assertNull(onFx(WatchPasteTest::dialog));
    }

    // ── The window ─────────────────────────────────────────────

    private void open() throws Exception {
        Watchlists lists = desk.context().watchlists();
        lists.insert(new Watchlist(ID, "Meine", List.of()), 0);
        WatchlistSettings settings = WatchOrder.OWN.in(WatchlistSettings.defaults()).withView(View.LINES).withWatchlist(ID);
        onFx(() -> {
            window = new WatchWindow(desk.context(), desk.workspace(), settings, changed -> Platform.runLater(() -> window.applySettings(changed)));
            stage = new Stage();
            stage.setScene(new Scene((Parent) window.node(), 420, 620));
            Theme.METAL.apply(stage.getScene());
            stage.setAlwaysOnTop(true);
            stage.setX(0);
            stage.setY(0);
            stage.show();
            stage.requestFocus();
            return null;
        });
    }

    private void put(List<WatchlistEntry> entries) throws Exception {
        desk.context().watchlists().update(ID, list -> list.withEntries(entries));
        await("the rows are there", () -> onFx(() -> cell(entries.getFirst().instrumentName()) != null));
        rows();
    }

    /** The keys belong to the rows. */
    private void rows() throws Exception {
        await("the rows have the keys", () -> onFx(() -> {
            stage.requestFocus();
            window.node().lookup("#watchlist-lines").requestFocus();
            return stage.isFocused() && window.node().lookup("#watchlist-lines").isFocused();
        }));
    }

    private String name(int value) {
        return values.get(value).instrumentName();
    }

    private List<String> names(String list) {
        return desk.context().watchlists().find(list).orElseThrow().entries().stream().map(WatchlistEntry::instrumentName).toList();
    }

    private IndexedCell<?> cell(String wanted) {
        return cells().filter(cell -> ((WatchRow) cell.getItem()).entry().instrumentName().equals(wanted)).findFirst().orElse(null);
    }

    private List<String> marked() {
        return cells().filter(IndexedCell::isSelected).map(cell -> ((WatchRow) cell.getItem()).entry().instrumentName()).toList();
    }

    private Stream<IndexedCell<?>> cells() {
        List<IndexedCell<?>> cells = new ArrayList<>();
        window.node().applyCss();
        ((Parent) window.node()).layout();
        for (Node node : window.node().lookupAll(".list-cell")) {
            if (node instanceof IndexedCell<?> cell && !cell.isEmpty() && cell.isVisible() && cell.getItem() instanceof WatchRow row && !row.isHead()) cells.add(cell);
        }
        return cells.stream();
    }

    // ── The preview ────────────────────────────────────────────

    /** Null while there is none. */
    private static Parent dialog() {
        return Window.getWindows().stream().filter(Window::isShowing).map(each -> each.getScene().getRoot()).filter(root -> root.lookup("#pasted-lines") != null).findFirst().orElse(null);
    }

    private String status() {
        return ((Label) dialog().lookup("#pasted-status")).getText();
    }

    private PastedLine line(int index) {
        return ((Parent) dialog().lookup("#pasted-lines")).getChildrenUnmodifiable().stream().filter(PastedLine.class::isInstance).map(PastedLine.class::cast).toList().get(index);
    }

    private List<String> lines() {
        return ((Parent) dialog().lookup("#pasted-lines")).getChildrenUnmodifiable().stream().filter(PastedLine.class::isInstance)
                .map(line -> {
                    TextField field = (TextField) line.lookup(".text-field");
                    return field != null && field.isVisible() ? field.getText() : ((Button) line.lookup(".pasted-name")).getText();
                }).toList();
    }

    private List<Boolean> ticks() {
        return Stream.iterate(0, line -> line + 1).limit(lines().size()).map(line -> (CheckBox) line(line).lookup(".check-box")).map(box -> box.isVisible() && box.isSelected()).toList();
    }

    private String written(int line) {
        return ((Label) line(line).lookup(".pasted-text")).getText();
    }

    private List<String> texts(String style) {
        return dialog().lookupAll(style).stream().filter(Node::isVisible).map(label -> ((Label) label).getText()).toList();
    }

    /** Enter is the answer of the dialog wherever the keys are, but for its fields. */
    private void take() throws Exception {
        onFx(() -> {
            dialog().lookup("#pasted-add").requestFocus();
            return null;
        });
        press(KeyCode.ENTER);
        await("the preview has gone", () -> onFx(() -> dialog() == null));
        await("the values are there", () -> onFx(() -> !marked().isEmpty()));
    }

    // ── Hands ──────────────────────────────────────────────────

    private void copy(String text) throws Exception {
        assertTrue(onFx(() -> {
            ClipboardContent content = new ClipboardContent();
            content.putString(text);
            return Clipboard.getSystemClipboard().setContent(content);
        }));
        assertFalse(onFx(() -> Clipboard.getSystemClipboard().hasFiles()));
    }

    private void keys(KeyCode key) throws Exception {
        onFx(() -> {
            robot.keyPress(KeyCode.CONTROL);
            robot.keyPress(key);
            robot.keyRelease(key);
            robot.keyRelease(KeyCode.CONTROL);
            return null;
        });
        Thread.sleep(80);
    }

    private void press(KeyCode key) throws Exception {
        onFx(() -> {
            robot.keyPress(key);
            robot.keyRelease(key);
            return null;
        });
        Thread.sleep(80);
    }

    private void type(String text) throws Exception {
        for (char one : text.toCharArray()) {
            press(one == ' ' ? KeyCode.SPACE : KeyCode.getKeyCode(String.valueOf(one).toUpperCase()));
        }
    }
}
