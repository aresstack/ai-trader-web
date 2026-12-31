package demo.ui.fx.ui;

import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.CustomMenuItem;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A filter with ticks, and a submenu whose entries only turn up while the program runs. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MultiChoiceMenuTest {
    private final List<Set<String>> told = new ArrayList<>();
    private Stage stage;
    /** The theme belongs to the whole program, and other tests run after this one. */
    private Theme before;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (stage != null) stage.close();
            if (before != null) ThemeManager.get().preview(before);
        });
    }

    @Test void nothingTickedMeansEverythingInAFilter() throws Exception {
        MultiChoiceMenu<String> menu = open();
        onFx(() -> {
            assertEquals("Alle Themen", menu.getText());
            box(menu, "Zinsen").setSelected(true);
            assertEquals("Zinsen", menu.getText());
            box(menu, "Politik").setSelected(true);
            menu.getItems().getFirst().fire();
        });
        assertEquals(List.of(Set.of("Zinsen"), Set.of("Zinsen", "Politik"), Set.of()), told);
        assertEquals("Alle Themen", menu.getText());
    }

    @ParameterizedTest @EnumSource(Theme.class) void aSubmenuShowsEveryEntryThatTurnedUpLater(Theme theme) throws Exception {
        MultiChoiceMenu<String> menu = open(theme);
        onFx(() -> menu.group("Rubriken", entries("Adhoc")));
        assertEquals(List.of("Zinsen", "Politik", "Adhoc"), look(menu));
        onFx(() -> menu.group("Rubriken", entries("Adhoc", "USA")));
        assertEquals(List.of("Zinsen", "Politik", "Adhoc", "USA"), look(menu), "after it was open once");

        // The list does not change under the mouse, but the next time it is complete.
        onFx(() -> {
            menu.show();
            menu.group("Rubriken", entries("Adhoc", "DAX und MDAX", "USA"));
            assertEquals(2, submenu(menu).getItems().size());
            menu.hide();
        });
        assertEquals(List.of("Zinsen", "Politik", "Adhoc", "DAX und MDAX", "USA"), look(menu), "after it was closed");
        onFx(() -> {
            assertEquals(2, menu.getItems().stream().filter(SeparatorMenuItem.class::isInstance).count(), "a line below the first entry and one above the submenu");
            menu.group("Rubriken", Map.of());
            assertEquals(1, menu.getItems().stream().filter(SeparatorMenuItem.class::isInstance).count());
            assertTrue(menu.getItems().stream().noneMatch(Menu.class::isInstance), "no submenu without entries");
        });
    }

    @Test void aChoiceWaitsForItsEntryAndStaysWhenOthersTurnUp() throws Exception {
        MultiChoiceMenu<String> menu = open();
        onFx(() -> {
            // A window remembers its filter; the entry for it comes with the first news.
            menu.setChosen(List.of("Politik", "c:USA"));
            assertEquals(Set.of("Politik"), menu.chosen());
            menu.group("Rubriken", entries("USA"));
            assertEquals(Set.of("Politik", "c:USA"), menu.chosen());
            assertEquals("Politik, USA", menu.getText());
            menu.group("Rubriken", entries("Adhoc", "USA"));
            assertEquals(Set.of("Politik", "c:USA"), menu.chosen());
            assertEquals(List.of(), told, "nobody chose anything");
            box(menu, "Politik").setSelected(false);
            assertEquals(List.of(Set.of("c:USA")), told);
        });
    }

    /** Another window can choose more than there are entries here. */
    @Test void aChoiceWithoutAnEntryNamesTheDropDownAndGoesLikeATick() throws Exception {
        MultiChoiceMenu<String> menu = open();
        onFx(() -> {
            menu.setChosen(List.of(), "Sport");
            assertEquals("Sport", menu.getText());
            assertEquals(Set.of(), menu.chosen());
            assertFalse(((CheckMenuItem) menu.choices().getFirst()).isSelected(), "it is not everything");
            menu.getItems().getFirst().fire();
            assertEquals("Alle Themen", menu.getText());
            assertEquals(List.of(Set.of()), told);

            menu.setChosen(List.of(), "Sport");
            box(menu, "Zinsen").setSelected(true);
            assertEquals("Zinsen", menu.getText(), "a tick takes its place");
            assertEquals(List.of(Set.of(), Set.of("Zinsen")), told);
        });
    }

    @Test void anOpenListTakesAChoiceFromElsewhereOnceItIsClosed() throws Exception {
        MultiChoiceMenu<String> menu = open();
        onFx(() -> {
            menu.show();
            box(menu, "Zinsen").setSelected(true);
            // What the first tick did elsewhere comes back after the second one.
            box(menu, "Politik").setSelected(true);
            menu.setChosen(List.of("Zinsen"));
            assertEquals(Set.of("Zinsen", "Politik"), menu.chosen(), "nothing changes under the mouse");
            menu.setChosen(List.of("Zinsen", "Politik"));
            menu.hide();
            assertEquals("Zinsen, Politik", menu.getText());
            menu.show();
            menu.setChosen(List.of("Politik"));
            menu.hide();
            assertEquals("Politik", menu.getText());
        });
    }

    @Test void theSameChoiceWithoutAMouse() throws Exception {
        MultiChoiceMenu<String> menu = open();
        onFx(() -> {
            menu.group("Rubriken", entries("USA"));
            assertEquals(List.of("Alle Themen", "Zinsen", "Politik", "USA (Rubriken)"), menu.choices().stream().map(MenuItem::getText).toList());
            CheckMenuItem usa = (CheckMenuItem) menu.choices().getLast();
            assertFalse(usa.isSelected());
            usa.setSelected(true);
            usa.fire();
            assertEquals(List.of(Set.of("c:USA")), told);
            assertTrue(((CheckMenuItem) menu.choices().getLast()).isSelected());
            menu.choices().getFirst().fire();
            assertEquals(Set.of(), menu.chosen());
        });
    }

    private MultiChoiceMenu<String> open() throws Exception {
        return open(Theme.METAL);
    }

    private MultiChoiceMenu<String> open(Theme theme) throws Exception {
        List<MultiChoiceMenu<String>> made = new ArrayList<>();
        onFx(() -> {
            MultiChoiceMenu<String> themes = new MultiChoiceMenu<String>("Nur bestimmte Themen", "Alle Themen").narrowing();
            themes.add("Zinsen", "Zinsen").add("Politik", "Politik");
            themes.setOnChosen(told::add);
            stage = new Stage();
            before = Theme.current();
            Scene scene = new Scene(new StackPane(themes), 600, 500);
            theme.apply(scene);
            stage.setScene(scene);
            stage.show();
            made.add(themes);
        });
        return made.getFirst();
    }

    /** What the opened list with its submenu shows, from top to bottom; every entry can be read on its ground. */
    private static List<String> look(MultiChoiceMenu<String> menu) throws Exception {
        onFx(menu::show);
        Thread.sleep(250);
        onFx(() -> submenu(menu).show());
        Thread.sleep(350);
        List<String> rows = new ArrayList<>();
        onFx(() -> {
            for (Window window : List.copyOf(Window.getWindows())) if (window instanceof ContextMenu) boxes(window.getScene().getRoot(), Color.WHITE, rows);
            menu.hide();
        });
        return rows;
    }

    /** @param behind the colour this part of the list stands on */
    private static void boxes(Node node, Color behind, List<String> rows) {
        if (node instanceof CheckBox box && box.getWidth() > 30 && box.getHeight() > 10) {
            Color written = (Color) box.getTextFill();
            assertTrue(Math.abs(written.getBrightness() - behind.getBrightness()) > 0.5, box.getText() + " is written in " + written + " on " + behind);
            rows.add(box.getText());
        }
        Color ground = node instanceof Region region && region.getBackground() != null && !region.getBackground().getFills().isEmpty()
                && region.getBackground().getFills().getLast().getFill() instanceof Color painted && painted.isOpaque() ? painted : behind;
        if (node instanceof Parent parent) for (Node child : parent.getChildrenUnmodifiable()) boxes(child, ground, rows);
    }

    private static Menu submenu(MultiChoiceMenu<String> menu) {
        return (Menu) menu.getItems().getLast();
    }

    private static CheckBox box(MultiChoiceMenu<String> menu, String label) {
        return menu.getItems().stream().filter(CustomMenuItem.class::isInstance).map(item -> ((CustomMenuItem) item).getContent())
                .filter(CheckBox.class::isInstance).map(CheckBox.class::cast).filter(box -> box.getText().equals(label)).findFirst().orElseThrow();
    }

    private static Map<String, String> entries(String... names) {
        Map<String, String> entries = new LinkedHashMap<>();
        for (String name : names) entries.put("c:" + name, name);
        return entries;
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void onFx(Step step) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test has started it.
        }
        FutureTask<Void> task = new FutureTask<>((Callable<Void>) () -> {
            step.run();
            return null;
        });
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
