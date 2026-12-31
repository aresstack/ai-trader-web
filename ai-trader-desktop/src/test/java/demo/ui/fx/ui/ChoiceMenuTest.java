package demo.ui.fx.ui;

import demo.ui.fx.Theme;
import demo.ui.fx.ui.ChoiceMenu.Entry;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The drop-down for one choice, with entries that come and go and with commands below them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ChoiceMenuTest {
    private static final Entry<String> RATES = new Entry<>("rates", "Zinsen", "3 neu", "Seit gestern"), OIL = new Entry<>("oil", "Öl", "", "");

    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test has started it.
        }
    }

    private static ChoiceMenu<String> menu() {
        return new ChoiceMenu<String>("Welche Nachrichten").add("all", "Alles").add("mine", "Meine");
    }

    /** What the open list says; a divider is a dash. */
    private static List<String> list(ChoiceMenu<String> menu) {
        return menu.getItems().stream().map(item -> item instanceof SeparatorMenuItem ? "-" : item.getText()).toList();
    }

    private static void choose(ChoiceMenu<String> menu, String text) {
        RadioMenuItem item = (RadioMenuItem) menu.getItems().stream().filter(one -> text.equals(one.getText())).findFirst().orElseThrow();
        item.setSelected(true);
        item.fire();
    }

    @Test void whatComesAndGoesStandsBelowWhatIsAlwaysThereAndCommandsAtTheEnd() throws Exception {
        onFx(() -> {
            ChoiceMenu<String> menu = menu();
            List<String> told = new ArrayList<>();
            menu.setOnChosen(told::add);
            menu.commands(List.of(new MenuItem("Neu …")));
            menu.entries(List.of(RATES, OIL));
            assertEquals(List.of("Alles", "Meine", "-", "Zinsen  ·  3 neu", "Öl", "-", "Neu …"), list(menu));

            choose(menu, "Zinsen  ·  3 neu");
            assertEquals(List.of("rates"), told);
            assertEquals("Zinsen", menu.getText(), "the closed drop-down shows the name alone");
            assertEquals("Welche Nachrichten\nSeit gestern", menu.getTooltip().getText());

            // Told again with another count it stays chosen, and only once is anything ticked.
            menu.entries(List.of(OIL, new Entry<>("rates", "Zinsen", "4 neu", "")));
            assertEquals("Zinsen", menu.getText());
            assertEquals(List.of("Zinsen  ·  4 neu"), menu.getItems().stream().filter(item -> item instanceof RadioMenuItem one && one.isSelected()).map(MenuItem::getText).toList());

            menu.entries(List.of(OIL));
            assertEquals("all", menu.wanted(), "without its entry the first one is chosen");
            assertEquals("Alles", menu.getText());
            assertEquals(List.of("rates"), told, "only the user's own choice is told");
            menu.entries(List.of());
            menu.commands(List.of());
            assertEquals(List.of("Alles", "Meine"), list(menu));
            return null;
        });
    }

    @Test void aLongNameIsCutOnTheClosedDropDownAndCompleteInItsTooltip() throws Exception {
        onFx(() -> {
            ChoiceMenu<String> menu = menu();
            String name = "Halbleiter und Zölle zwischen USA und China";
            menu.entries(List.of(new Entry<>("long", name, "", "")));
            choose(menu, name);
            assertEquals("Halbleiter und Zölle zwisch…", menu.getText());
            assertEquals("Welche Nachrichten\n" + name, menu.getTooltip().getText());
            menu.setLongest(16);
            assertEquals("Halbleiter und…", menu.getText());
            return null;
        });
    }

    @Test void anOpenListDoesNotChangeUnderTheMouse() throws Exception {
        ChoiceMenu<String> menu = onFx(() -> {
            ChoiceMenu<String> made = menu();
            made.entries(List.of(RATES));
            Stage stage = new Stage();
            Scene scene = new Scene(new StackPane(made), 300, 200);
            Theme.METAL.apply(scene);
            stage.setScene(scene);
            stage.show();
            made.show();
            return made;
        });
        onFx(() -> {
            assertTrue(menu.isShowing());
            menu.entries(List.of(OIL));
            menu.commands(List.of(new MenuItem("Neu …")));
            assertEquals(List.of("Alles", "Meine", "-", "Zinsen  ·  3 neu"), list(menu));
            menu.hide();
            return null;
        });
        onFx(() -> {
            assertEquals(List.of("Alles", "Meine", "-", "Öl", "-", "Neu …"), list(menu), "closed it takes over what came meanwhile");
            ((Stage) menu.getScene().getWindow()).close();
            return null;
        });
    }

    private static <T> T onFx(Callable<T> task) throws Exception {
        FutureTask<T> future = new FutureTask<>(task);
        Platform.runLater(future);
        return future.get(60, TimeUnit.SECONDS);
    }
}
