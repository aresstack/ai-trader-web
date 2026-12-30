package demo.ui.fx.ui;

import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tabs that are opened and closed: always one in front, all of them reachable whatever the width, names only cut where they must be. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TabRowTest {
    private static final List<TabRow.Tab> THREE = List.of(new TabRow.Tab("a", "Demo Industrie AG", "DEMOA1", null),
            new TabRow.Tab("b", "Arvenix Systems", "ARVX", null), new TabRow.Tab("c", "Demo-Index 12", "DEMOIX", null));
    private final List<String> told = new ArrayList<>();
    private Stage stage;
    private TabRow row;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // another test of this run started the toolkit
        }
        onFx(() -> {
            row = new TabRow("Reiter").setOnShow(id -> told.add("show " + id)).setOnClose(id -> told.add("close " + id)).setOnNew(() -> told.add("new"));
            stage = new Stage();
            VBox root = new VBox(row);
            root.getStyleClass().add("center-area");
            Scene scene = new Scene(root, 640, 60);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            return null;
        });
    }

    @AfterEach void shut() throws Exception {
        onFx(() -> {
            stage.close();
            return null;
        });
    }

    @Test void oneTabIsNoChoiceAndCannotBeClosed() throws Exception {
        onFx(() -> {
            show(List.of(THREE.get(0)), "a", 640);
            assertEquals(List.of("Demo Industrie AG"), names());
            assertFalse(row.lookup("#tab-close-a").isVisible());
            assertFalse(row.lookup("#tab-a .toggle-button").isVisible(), "it says what the window is about");
            assertTrue(row.lookup("#tab-new").isVisible());
            return null;
        });
    }

    @Test void aClickBringsATabToTheFrontAndTheCrossOrTheMiddleButtonClosesIt() throws Exception {
        onFx(() -> {
            show(THREE, "a", 640);
            assertEquals(List.of("Demo Industrie AG", "Arvenix Systems", "Demo-Index 12"), names());
            button("a").fire();
            assertEquals(List.of(), told, "it is in front already");
            assertTrue(button("a").isSelected());
            button("b").fire();
            click("tab-c", MouseButton.MIDDLE);
            ((javafx.scene.control.Button) row.lookup("#tab-close-a")).fire();
            ((javafx.scene.control.Button) row.lookup("#tab-new")).fire();
            assertEquals(List.of("show b", "close c", "close a", "new"), told);
            return null;
        });
    }

    @Test void whereItIsNarrowTheNamesBehindGetShorterFirst() throws Exception {
        onFx(() -> {
            show(THREE, "b", 640);
            double wide = row.prefWidth(-1);
            show(THREE, "b", wide);
            assertEquals(List.of("Demo Industrie AG", "Arvenix Systems", "Demo-Index 12"), names());
            show(THREE, "b", wide - 1);
            assertEquals(List.of("Demo Industrie AG", "Arvenix Systems", "DEMOIX"), names());
            show(THREE, "b", wide - 60);
            assertEquals(List.of("DEMOA1", "Arvenix Systems", "DEMOIX"), names(), "the one in front keeps its name");
            assertFalse(row.lookup("#tab-rest").isVisible());
            return null;
        });
    }

    @Test void whatHasNoRoomIsInAListAtTheEndButNeverTheTabInFront() throws Exception {
        onFx(() -> {
            show(THREE, "c", 240);
            assertEquals(List.of("DEMOA1", "DEMOIX"), names());
            assertTrue(row.lookup("#tab-rest").isVisible());
            show(THREE, "c", 160);
            assertEquals(List.of("DEMOIX"), names());
            show(THREE, "c", 110);
            for (Node part : row.getChildrenUnmodifiable()) if (part.isVisible()) assertTrue(part.getBoundsInParent().getMaxX() <= 110, part + " ends at " + part.getBoundsInParent().getMaxX());
            assertEquals("Demo Industrie AG", ((ToggleButton) row.lookup("#tab-a .toggle-button")).getText(), "an advisor reads the whole name");
            show(THREE, "c", 640);
            assertEquals(3, names().size(), "with room again all are back");
            return null;
        });
    }

    @Test void aRightClickOffersWhatTheWindowKnowsAndClosing() throws Exception {
        onFx(() -> {
            row.setMore(id -> List.of(new MenuItem("Grün")));
            show(THREE, "a", 640);
            assertEquals(List.of("Grün", "–", "Reiter schließen", "Andere schließen"), row.entries("b").stream().map(item -> item.getText() == null ? "–" : item.getText()).toList());
            row.entries("b").get(3).fire();
            assertEquals(List.of("close a", "close c"), told);
            show(List.of(THREE.get(0)), "a", 640);
            assertEquals(List.of("Grün"), row.entries("a").stream().map(MenuItem::getText).toList());
            return null;
        });
    }

    /** For the eye: this row, the tabs that are always the same and the views of "Unternehmen" side by side. */
    @Test void allTabsLookAlike() throws Exception {
        for (Theme theme : Theme.values()) onFx(() -> {
            ThemeManager.get().preview(theme);
            ToggleButton first = new ToggleButton("Profil"), second = new ToggleButton("Bilanz");
            for (ToggleButton pill : List.of(first, second)) pill.getStyleClass().add("pill");
            first.setSelected(true);
            TabPane fixed = new TabPane(new Tab("Profil", new Label("Inhalt")), new Tab("Bilanz", new Label("Inhalt")));
            fixed.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            VBox root = new VBox(new Toolbar(first, second), fixed, row(THREE, "b", 640));
            root.getStyleClass().add("center-area");
            Scene scene = new Scene(root, 640, 120);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            root.applyCss();
            root.layout();
            Region tab = (Region) fixed.lookup(".tab");
            assertEquals(30, ((Region) fixed.lookup(".tab-header-area")).getHeight(), "as high as a tool bar");
            assertEquals(first.getHeight(), tab.getHeight());
            // The coloured part of a tab leaves three pixels at either side.
            assertEquals(first.getWidth(), tab.getWidth() - 6, 1);
            assertEquals(first.localToScene(0, 0).getX(), tab.localToScene(3, 0).getX(), 0.5);
            assertEquals(first.getHeight(), ((Region) row.lookup("#tab-b")).getHeight());
            UiPreview.write(root, "tabs-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
            return null;
        });
    }

    // ── Helpers ─────────────────────────────────────────────────

    private TabRow row(List<TabRow.Tab> tabs, String front, double width) {
        row.show(tabs, front);
        row.setMinWidth(width);
        row.setMaxWidth(width);
        return row;
    }

    private void show(List<TabRow.Tab> tabs, String front, double width) {
        row(tabs, front, width);
        stage.getScene().getRoot().applyCss();
        stage.getScene().getRoot().layout();
    }

    private List<String> names() {
        List<String> names = new ArrayList<>();
        for (Node part : row.getChildrenUnmodifiable()) {
            if (!part.isVisible() || !(part.lookup(".tab-name") instanceof Label name)) continue;
            assertTrue(name.getWidth() >= name.prefWidth(-1) - 1, name.getText() + " is cut");
            names.add(name.getText());
        }
        return names;
    }

    private ToggleButton button(String id) {
        return (ToggleButton) row.lookup("#tab-" + id + " .toggle-button");
    }

    private void click(String id, MouseButton button) {
        Node node = row.lookup("#" + id);
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, button, 1, false, false, false, false, false, button == MouseButton.MIDDLE, false, true, false, true, null));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
