package demo.ui.fx.ui;

import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.GridPane;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Line;
import javafx.scene.shape.Path;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The small course: right colour, right place, and light enough for every row of a table. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SparklineTest {
    private Theme before;

    @BeforeEach void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        before = ThemeManager.get().theme();
    }

    @AfterEach void restore() throws Exception {
        fx(() -> {
            ThemeManager.get().preview(before);
            return null;
        });
    }

    @Test void colourFollowsTheReferenceAndTheLineItsOwnPlaces() throws Exception {
        fx(() -> {
            Sparkline course = new Sparkline();
            assertTrue(course.empty());
            // Half a day: rose above yesterday's 100 and stands at 103.
            course.show(List.of(0.0, 0.25, 0.5), List.of(100.0, 104.0, 103.0), 100);
            course.resize(104, 24);
            course.layout();
            assertTrue(course.getStyleClass().contains("up"));
            Circle end = part(course, "end", Circle.class);
            assertEquals(52, end.getCenterX(), 0.01, "half the day fills half the width");
            assertEquals(2 + 20 * 0.25, end.getCenterY(), 0.01, "a quarter below the high");
            Line reference = part(course, "reference", Line.class);
            assertTrue(reference.isVisible());
            assertEquals(22.5, reference.getStartY(), 0.01, "yesterday's close is the lowest price here");

            course.show(List.of(100, 99, 98.5), 100);
            course.layout();
            assertTrue(course.getStyleClass().contains("down"));
            assertFalse(course.getStyleClass().contains("up"));
            course.show(List.of(5, 6, 5), null);
            course.layout();
            assertTrue(course.getStyleClass().contains("flat"), "without a reference the first value is the measure");
            assertFalse(part(course, "reference", Line.class).isVisible());

            course.show(List.of(7, 7, 7), 7);
            course.layout();
            assertEquals(12, part(course, "end", Circle.class).getCenterY(), 0.01, "no movement lies in the middle");
            course.clear();
            course.layout();
            assertFalse(part(course, "line", Path.class).isVisible());
            return null;
        });
    }

    @Test void aroundAMomentOnlyWhatCameAfterItCounts() throws Exception {
        fx(() -> {
            Sparkline course = new Sparkline();
            // It had risen to 100 before a report and stands at 96 since.
            course.around(List.of(90, 95, 100, 98, 96), 2);
            course.resize(104, 24);
            course.layout();
            assertTrue(course.getStyleClass().contains("down"), "measured against the last price before, not against the first one");
            Line moment = part(course, "moment", Line.class);
            assertTrue(moment.isVisible());
            assertEquals(52.5, moment.getStartX(), 0.01, "two of four steps are half the width");
            assertEquals(3, part(course, "before", Path.class).getElements().size());
            assertEquals(3, part(course, "line", Path.class).getElements().size(), "begins at the last price that knew nothing");
            assertEquals(2.5, part(course, "reference", Line.class).getStartY(), 0.01, "that price is the highest here");

            // Nobody has traded since.
            course.around(List.of(90, 95, 100), 2);
            course.layout();
            assertTrue(course.getStyleClass().contains("flat"));
            assertTrue(part(course, "before", Path.class).isVisible());
            assertTrue(moment.isVisible());
            assertFalse(part(course, "line", Path.class).isVisible());

            course.show(List.of(1, 2), null);
            course.layout();
            assertFalse(moment.isVisible(), "a course without such a moment");
            assertFalse(part(course, "before", Path.class).isVisible());
            return null;
        });
    }

    @Test void aLongCourseKeepsItsPeaksButNotItsPoints() throws Exception {
        fx(() -> {
            List<Double> values = new ArrayList<>();
            for (int i = 0; i < 20_000; i++) values.add(50 + Math.sin(i / 900.0) + (i == 12_345 ? 9 : 0));
            Sparkline course = new Sparkline();
            course.show(values, null);
            course.resize(80, 20);
            course.layout();
            Path line = part(course, "line", Path.class);
            assertTrue(line.getElements().size() < 400, "points " + line.getElements().size());
            double top = line.getBoundsInLocal().getMinY();
            assertTrue(top < 4, "the single peak still reaches the top: " + top);
            return null;
        });
    }

    @Test void looksRightInBothThemes() throws Exception {
        for (Theme theme : Theme.values()) {
            fx(() -> {
                ThemeManager.get().preview(theme);
                GridPane rows = new GridPane();
                rows.setHgap(14);
                rows.setVgap(8);
                rows.setPadding(new Insets(12));
                rows.getStyleClass().add("today");
                rows.setStyle("-fx-background-color: -at-surface;");
                double[][] sizes = {{48, 14}, {80, 20}, {220, 60}};
                List<List<Double>> courses = List.of(walk(1, 0.05), walk(2, -0.05), walk(3, 0), List.of(100.0, 100.0));
                for (int row = 0; row < courses.size(); row++) {
                    rows.add(new Label("Kurs " + (row + 1)), 0, row);
                    for (int size = 0; size < sizes.length; size++) {
                        Sparkline course = new Sparkline();
                        course.setPrefSize(sizes[size][0], sizes[size][1]);
                        List<Double> places = new ArrayList<>();
                        List<Double> values = courses.get(row);
                        for (int i = 0; i < values.size(); i++) places.add(i / (values.size() - 1.0) * (row == 1 ? 0.6 : 1));
                        course.show(places, values, 100);
                        rows.add(course, size + 1, row);
                    }
                }
                Scene scene = new Scene(rows);
                ThemeManager.get().style(scene);
                rows.applyCss();
                rows.layout();
                UiPreview.write(rows, "sparkline-" + theme.name().toLowerCase() + ".png");
                return null;
            });
        }
    }

    private static List<Double> walk(long seed, double drift) {
        java.util.Random random = new java.util.Random(seed);
        List<Double> values = new ArrayList<>();
        double value = 100;
        for (int i = 0; i < 60; i++) values.add(value += random.nextGaussian() * 0.25 + drift);
        return values;
    }

    private static <T> T part(Sparkline course, String style, Class<T> type) {
        return type.cast(course.lookup("." + style));
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
