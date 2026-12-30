package demo.ui.fx.research.alerts;

import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertView;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.alerts.Alert;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.IconButton;
import javafx.event.Event;
import javafx.geometry.Orientation;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.text.Text;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window of the alarms in the running demo: it is filled, follows the prices, and everything can be done in it. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class AlertsWindowTest {
    @TempDir Path home;
    private DemoDesk program;
    private int menus;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private AlertDesk desk() {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    private void open() throws Exception {
        program = DemoDesk.openWithAlarms(home);
        program.run(new WorkspaceCommand.OpenPanel(PanelKind.ALERTS, null, null, true));
        await("the window is there", () -> onFx(() -> DemoDesk.control("alerts-table", TableView.class).isPresent()));
    }

    @SuppressWarnings("unchecked")
    private TableView<AlertsPanel.Row> table() {
        return (TableView<AlertsPanel.Row>) DemoDesk.control("alerts-table", TableView.class).orElseThrow();
    }

    private List<String> names() throws Exception {
        return onFx(() -> table().getItems().stream().map(row -> row.view().alert().instrument() == null ? "Alle Werte" : row.view().alert().name()).toList());
    }

    private String status() throws Exception {
        return onFx(() -> DemoDesk.control("alerts-status", Label.class).orElseThrow().getText());
    }

    private AlertView view(String name) {
        return desk().views().stream().filter(view -> view.alert().name().equals(name)).findFirst().orElseThrow();
    }

    private void choose(String name) throws Exception {
        onFx(() -> {
            TableView<AlertsPanel.Row> table = table();
            table.requestFocus();
            table.getSelectionModel().clearSelection();
            for (int i = 0; i < table.getItems().size(); i++) {
                if (table.getItems().get(i).view().alert().name().equals(name)) table.getSelectionModel().select(i);
            }
            return null;
        });
    }

    /** What the menu of the chosen row offers. */
    private List<MenuItem> menu() throws Exception {
        List<MenuItem> items = onFx(() -> {
            Node row = row(table().getSelectionModel().getSelectedItem().view().alert().name()).orElseThrow();
            Point2D at = row.localToScreen(60, 10);
            Event.fireEvent(row, new ContextMenuEvent(row, row, ContextMenuEvent.CONTEXT_MENU_REQUESTED, 60, 10, at.getX(), at.getY(), false, null));
            return List.copyOf(table().getContextMenu().getItems());
        });
        Thread.sleep(300);
        onFx(() -> {
            UiPreview.screen("alerts-window-menu-" + ++menus + ".png");
            table().getContextMenu().hide();
            return null;
        });
        return items;
    }

    private void press(String entry) throws Exception {
        MenuItem item = menu().stream().filter(one -> entry.equals(one.getText())).findFirst().orElseThrow();
        onFx(() -> {
            item.fire();
            return null;
        });
    }

    private Optional<TableRow<?>> row(String name) {
        return table().lookupAll(".table-row-cell").stream().filter(node -> node instanceof TableRow<?> row && row.getItem() instanceof AlertsPanel.Row alarm
                && alarm.view().alert().name().equals(name)).<TableRow<?>>map(node -> (TableRow<?>) node).findFirst();
    }

    /** Makes the column of windows on the right so wide, 0 to 1. */
    private void wide(double share) throws Exception {
        onFx(() -> {
            Parent parent = table().getParent();
            while (!(parent instanceof SplitPane pane && pane.getOrientation() == Orientation.HORIZONTAL)) parent = parent.getParent();
            SplitPane split = (SplitPane) parent;
            split.setDividerPosition(split.getDividers().size() - 1, 1 - share);
            return null;
        });
        Thread.sleep(600);
    }

    private void theme(Theme theme) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            return null;
        });
        Thread.sleep(300);
    }

    @Test void theWindowIsFilledAndFollowsThePrices() throws Exception {
        open();
        await("the prices are there", () -> desk().views().stream().filter(view -> view.state() == AlertView.State.ARMED && view.mark() != null)
                .allMatch(view -> view.distance() != null));
        List<String> names = names();
        assertEquals("Demo Versicherung AG", names.getFirst(), "a proposal waits for an answer: " + names);
        assertEquals("Demo Technologie AG", names.get(1), "then the nearest one");
        Thread.sleep(700);
        assertTrue(onFx(() -> table().getStyleClass().contains("two-lines")), "in the narrow column the alarm stands below the name");
        assertTrue(onFx(() -> table().lookupAll(".table-cell, .label").stream().filter(Labeled.class::isInstance).map(Labeled.class::cast)
                .noneMatch(cell -> cell.getText() != null && cell.getText().startsWith("Demo") && cut(cell))), "no name is cut");
        program.shot("alerts-window-narrow.png");
        String id = onFx(() -> program.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.ALERTS).findFirst().orElseThrow().panelId());
        String read = program.call("view_read", Map.of("panel", id));
        assertTrue(read.contains("Demo Technologie AG über 63,90 €") && read.contains("noch 0,9 %"), read);
        theme(Theme.DARK);
        program.shot("alerts-window-narrow-dark.png");
        theme(Theme.METAL);
        wide(0.48);
        assertFalse(onFx(() -> table().getStyleClass().contains("two-lines")), "with more room it has a column of its own");
        await("the small lines are drawn", () -> onFx(() -> table().lookupAll(".alert-course").stream().filter(node -> node.lookup(".way").isVisible()).count() >= 5));
        program.shot("alerts-window.png");

        // One goes off: it moves to the top and says when and at what price.
        choose("Demo Chemie AG");
        press("Jetzt auslösen (Demo)");
        await("it has gone off", () -> view("Demo Chemie AG").state() == AlertView.State.FRESH);
        await("it stands on top", () -> names().getFirst().equals("Demo Chemie AG"));
        assertTrue(status().startsWith("1 ausgelöst · 1 Vorschlag"), status());
        Thread.sleep(500);
        theme(Theme.DARK);
        program.shot("alerts-window-dark.png");
        theme(Theme.METAL);
        wide(0.25);
        program.shot("alerts-window-fresh.png");

        // The bell of the row confirms it.
        onFx(() -> {
            ((ButtonBase) row("Demo Chemie AG").orElseThrow().lookup(".alert-state").lookup(".icon-button")).fire();
            return null;
        });
        await("it is done", () -> view("Demo Chemie AG").state() == AlertView.State.DONE);
        await("it has gone down again", () -> !names().getFirst().equals("Demo Chemie AG"));
    }

    /** Whether the text is drawn with an ellipsis. */
    private static boolean cut(Labeled cell) {
        return cell.getChildrenUnmodifiable().stream().filter(Text.class::isInstance).map(Text.class::cast).anyMatch(text -> !text.getText().equals(cell.getText()));
    }

    @Test void everythingCanBeDoneInTheList() throws Exception {
        open();
        // A marked row changes no other window, a picked one is what they show.
        choose("Demo Bank AG");
        Thread.sleep(400);
        assertFalse(onFx(() -> program.workspace().selection(WorkspaceState.DEFAULT_GROUP))
                .filter(focus -> focus.instrument().name().equals("Demo Bank AG")).isPresent(), "the user can walk through the alarms");
        onFx(() -> {
            table().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("the other windows follow", () -> onFx(() -> program.workspace().selection(WorkspaceState.DEFAULT_GROUP))
                .filter(focus -> focus.instrument().name().equals("Demo Bank AG")).isPresent());
        assertEquals(AlertView.State.OFF, view("Demo Bank AG").state());
        press("Einschalten");
        assertTrue(view("Demo Bank AG").alert().on());

        // Deleted, and taken back from the card.
        press("Löschen");
        assertTrue(desk().views().stream().noneMatch(view -> view.alert().name().equals("Demo Bank AG")));
        await("the card offers a way back", () -> onFx(() -> action("Rückgängig").isPresent()));
        onFx(() -> {
            action("Rückgängig").orElseThrow().fire();
            return null;
        });
        await("it is there again", () -> names().contains("Demo Bank AG"));

        // The proposal of an advisor is answered in its row; an advisor cannot press that.
        IconButton yes = onFx(() -> (IconButton) row("Demo Versicherung AG").orElseThrow().lookup(".alert-answers").lookup(".icon-button"));
        assertFalse(onFx(() -> yes.getProperties().containsKey("aitrader.advisor.may-press")));
        onFx(() -> {
            yes.fire();
            return null;
        });
        assertFalse(view("Demo Versicherung AG").alert().proposed());
        assertTrue(view("Demo Versicherung AG").alert().on());
        await("nothing is left to answer", () -> onFx(() -> row("Demo Versicherung AG").orElseThrow().lookup(".alert-answers") == null));

        // Only what has gone off.
        ChoiceMenu<?> filter = onFx(() -> DemoDesk.control("alerts-filter", ChoiceMenu.class).orElseThrow());
        onFx(() -> {
            filter.getItems().stream().filter(item -> item.getText().equals("Ausgelöst")).findFirst().orElseThrow().fire();
            return null;
        });
        await("one is left", () -> names().equals(List.of("Demo Energie AG")));

        // The button above the list opens the strip for the security in focus.
        onFx(() -> {
            DemoDesk.control("alerts-add", IconButton.class).orElseThrow().fire();
            return null;
        });
        await("the strip is there", () -> onFx(() -> program.services().find(AlertActions.class).orElseThrow().showing() != null));
        assertEquals("Demo Bank AG", onFx(() -> ((MenuButton) program.services().find(AlertActions.class).orElseThrow().showing().lookup("#alert-subject")).getText()),
                "for the security the other windows show");
        Thread.sleep(500);
        onFx(() -> {
            UiPreview.screen("alerts-window-add.png");
            return null;
        });
        onFx(() -> {
            program.services().find(AlertActions.class).orElseThrow().close();
            return null;
        });
        List<Alert> before = desk().all();
        program.close();
        program = null;

        // The next start shows the same list in the same way.
        open();
        await("the alarms are back", () -> desk().all().size() == before.size());
        await("so is the choice", () -> names().equals(List.of("Demo Energie AG")));
    }

    private Optional<ButtonBase> action(String label) {
        Node root = program.stage().getScene().getRoot();
        return root.lookupAll(".notice-action").stream().filter(node -> node instanceof ButtonBase button && label.equals(button.getText()))
                .map(ButtonBase.class::cast).findFirst();
    }
}
