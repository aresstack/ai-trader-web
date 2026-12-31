package demo.ui.fx.ui;

import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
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

/** Names and fields stand in columns, however wide the window is and whatever fields there are. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FieldGridTest {
    private static final List<String> NAMES = List.of("Basiswert", "Vorauswahl", "Basispreis", "Restlaufzeit", "Fällig", "Emittent", "Knock-Out = Basispreis"), FURTHER = List.of("Hebel", "Spread in %");

    private final FieldGrid grid = new FieldGrid(), further = new FieldGrid();
    private final List<Region> fields = new ArrayList<>();
    private VBox form;

    @BeforeAll static void start() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
    }

    private static <T> T onFx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private void show(double width) {
        if (form == null) {
            grid.alignWith(further);
            for (String name : NAMES) add(grid, name);
            for (String name : FURTHER) add(further, name);
            form = new VBox(4, grid, further);
            ThemeManager.get().style(new Scene(form, width, 400));
        }
        form.resize(width, 400);
        form.applyCss();
        form.layout();
    }

    private void add(FieldGrid to, String name) {
        Region field = name.equals("Fällig") ? FieldGrid.range(new TextField(), new TextField()) : new TextField();
        fields.add(field);
        to.add(name, field);
    }

    private static Label name(Region field) {
        FieldGrid grid = (FieldGrid) field.getParent();
        return (Label) grid.getChildren().get(grid.getChildren().indexOf(field) - 1);
    }

    /** Where the columns of fields begin, from left to right. */
    private static List<Double> columns(List<Region> fields) {
        return fields.stream().map(Node::getLayoutX).distinct().sorted().toList();
    }

    @Test void namesAndFieldsStandBelowEachOther() throws Exception {
        onFx(() -> {
            show(620);
            assertEquals(2, columns(fields).size(), "two columns, those of both forms at the same places: " + columns(fields));
            assertEquals(1, fields.stream().map(Region::getWidth).distinct().count(), "all fields are equally wide");
            for (Region field : fields) {
                Label name = name(field);
                assertTrue(name.getWidth() >= Math.floor(name.prefWidth(-1)), name.getText() + " is not cut");
                assertTrue(name.getLayoutX() + name.getWidth() <= field.getLayoutX(), name.getText() + " stands before its field");
                assertTrue(field.getLayoutX() + field.getWidth() <= 620, name.getText() + " is in sight");
            }
            assertEquals(List.of("Basiswert", "Vorauswahl", "Basispreis", "Restlaufzeit"), fields.subList(0, 7).stream().filter(field -> field.getLayoutX() == fields.getFirst().getLayoutX()).map(field -> name(field).getText()).toList(),
                    "a column is read from top to bottom");
            assertEquals(4 * Ui.CONTROL_HEIGHT + 3 * 4, grid.getHeight());
            return null;
        });
    }

    @Test void aWideWindowHasMoreColumnsAndANarrowOneNeverCutsAField() throws Exception {
        onFx(() -> {
            show(1100);
            assertTrue(columns(fields).size() >= 3, columns(fields).toString());
            assertTrue(fields.getFirst().getWidth() <= 210, "a field is no line");
            show(300);
            assertEquals(1, columns(fields).size());
            assertTrue(fields.getFirst().getWidth() > 120);
            return null;
        });
    }

    @Test void whatIsHiddenTakesNoRoom() throws Exception {
        onFx(() -> {
            show(620);
            add(further, "Implizite Volatilität in %");
            form.layout();
            double first = fields.getFirst().getLayoutX();
            further.setVisible(false);
            further.setManaged(false);
            form.applyCss();
            form.layout();
            assertTrue(fields.getFirst().getLayoutX() <= first);
            assertTrue(columns(fields.subList(0, 7)).size() >= 2);
            return null;
        });
    }

    @Test void looksRightInBothThemes() throws Exception {
        onFx(() -> {
            show(620);
            for (Theme theme : Theme.values()) {
                ThemeManager.get().preview(theme);
                form.applyCss();
                form.layout();
                UiPreview.write(form, "field-grid-" + (theme == Theme.DARK ? "dark" : "metal") + ".png");
            }
            ThemeManager.get().preview(Theme.values()[0]);
            return null;
        });
    }
}
