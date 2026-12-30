package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonReport.Column;
import com.aresstack.aitrader.application.python.PythonReport.Kind;
import demo.ui.fx.theme.ThemeManager;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LabTableTest {
    private static final String LONG = "Eine sehr lange Überschrift, die in keinem schmalen Fenster ganz zu lesen ist und deshalb zuerst nachgibt";

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @Test void entriesReadAsGermanFigures() throws Exception {
        onFx(() -> {
            LabTable table = table();
            assertEquals(List.of("Öl AG", "1.234.567,50", "2.025", "ja", "31.12.2025"), row(table, 0));
            assertEquals(List.of("Zink SE", "–", "12.000", "nein", "02.01.2026"), row(table, 1));
            return null;
        });
    }

    @Test void yearsHaveNoDot() throws Exception {
        onFx(() -> {
            LabTable table = shown(new PythonReport.Table("", List.of(new Column("Jahr", Kind.NUMBER, 0)), List.of(List.of(2025L), List.of(2026L)), 0, 0, 0), 400);
            assertEquals(List.of("2025"), row(table, 0));
            return null;
        });
    }

    @Test void columnsSortByWhatTheyMean() throws Exception {
        onFx(() -> {
            LabTable table = table();
            assertEquals(List.of("Ähre KG", "Öl AG", "Zink SE"), sorted(table, 0));
            assertEquals(List.of("Zink SE", "Ähre KG", "Öl AG"), sorted(table, 1), "what is missing comes first");
            assertEquals(List.of("Ähre KG", "Öl AG", "Zink SE"), sorted(table, 4), "by time, not by letters");
            return null;
        });
    }

    @Test void aSpreadsheetTakesTheTable() throws Exception {
        onFx(() -> {
            assertEquals("Wert\tUmsatz\tStück\tgestiegen\tTag\nÖl AG\t1234567,5\t2025\tja\t31.12.2025\nZink SE\t\t12000\tnein\t02.01.2026\nÄhre KG\t-3,25\t7\tja\t05.11.2024", table().copy("\t"));
            LabTable news = shown(new PythonReport.Table("", List.of(new Column("Meldung", Kind.TEXT, 0)),
                    List.of(List.of("=SUM(A1:A9)"), List.of("Umsatz; Gewinn"), List.of("Er sagte \"ja\"")), 0, 0, 0), 400);
            assertEquals("Meldung\n'=SUM(A1:A9)\n\"Umsatz; Gewinn\"\n\"Er sagte \"\"ja\"\"\"", news.copy(";"), "a headline is never a formula");
            return null;
        });
    }

    @Test void longTextsGiveWayBeforeFiguresDo() throws Exception {
        onFx(() -> {
            PythonReport.Table news = new PythonReport.Table("", List.of(new Column("Zeit", Kind.TIME, 0), new Column("Meldung", Kind.TEXT, 0), new Column("Kurs", Kind.NUMBER, 2)),
                    List.of(Arrays.asList("30.12.2026 09:15", LONG, 1234.5)), 0, 0, 0);
            LabTable wide = shown(news, 1200), narrow = shown(news, 520);
            assertTrue(wide.getColumns().get(1).getWidth() > 500, "whole in a wide window");
            assertEquals(wide.getColumns().get(0).getWidth(), narrow.getColumns().get(0).getWidth());
            assertEquals(wide.getColumns().get(2).getWidth(), narrow.getColumns().get(2).getWidth());
            double needed = narrow.getColumns().stream().mapToDouble(TableColumn::getWidth).sum();
            assertTrue(needed <= 520, "no bar at the bottom: " + needed);
            assertTrue(narrow.getColumns().get(1).getWidth() >= 290);
            return null;
        });
    }

    @Test void aNarrowWindowNeedsOneBarNotTwo() throws Exception {
        onFx(() -> {
            LabTable table = shown(new PythonReport.Table("", List.of(new Column("Name", Kind.TEXT, 0), new Column("Schwankung % im Jahr", Kind.NUMBER, 2),
                    new Column("größter Rückgang %", Kind.NUMBER, 2)), List.of(Arrays.asList("Regel", 1.5, 2.5), Arrays.asList("Einfach halten", 1.5, 2.5)), 1, 0, 0), 260);
            for (Node bar : table.lookupAll(".scroll-bar")) {
                boolean sideways = ((ScrollBar) bar).getOrientation() == Orientation.HORIZONTAL;
                assertEquals(sideways, bar.isVisible() && bar.getLayoutBounds().getWidth() > 0, (sideways ? "sideways " : "down ") + bar.getLayoutBounds());
            }
            return null;
        });
    }

    @Test void theProgramsOwnNamesReadInGerman() throws Exception {
        onFx(() -> {
            LabTable table = shown(new PythonReport.Table("", List.of(new Column("", Kind.TEXT, 0), new Column("close", Kind.NUMBER, 2), new Column("change_month", Kind.NUMBER, 2),
                    new Column("change", Kind.TEXT, 0), new Column("close · mean", Kind.NUMBER, 2), new Column("Mein close", Kind.NUMBER, 2)),
                    List.of(Arrays.asList("count", 43L, 1.5, "down", 2.5, 3.5)), 1, 0, 0), 900);
            assertEquals(List.of("", "Schluss", "Veränderung in einem Monat", "Änderung", "Schluss · Durchschnitt", "Mein close"),
                    table.getColumns().stream().map(TableColumn::getText).toList());
            assertEquals(List.of("Anzahl", "43", "1,50", "herab", "2,50", "3,50"), row(table, 0));
            assertTrue(table.copy(";").startsWith(";Schluss;Veränderung in einem Monat;"), table.copy(";"));
            return null;
        });
    }

    @Test void aFewMoreRowsAreNotWorthABar() throws Exception {
        onFx(() -> {
            assertEquals(25 + 18 * 24 + 3, numbers(18).prefHeight(400));
            assertEquals(25 + 14 * 24 + 3, numbers(40).prefHeight(400));
            return null;
        });
    }

    /** Entries of every width: one of them always hits the 80 that JavaFX takes for "nobody said how wide". */
    @Test void everyColumnIsAsWideAsItsEntries() throws Exception {
        onFx(() -> {
            for (int letters = 1; letters < 24; letters++) {
                LabTable table = shown(new PythonReport.Table("", List.of(new Column("a", Kind.TEXT, 0), new Column("b", Kind.NUMBER, 2)),
                        List.of(Arrays.asList("i".repeat(letters * 2), -8.88), Arrays.asList("l", 88.88)), 1, 0, 0), 600);
                double wide = table.getColumns().stream().mapToDouble(TableColumn::getWidth).sum();
                assertTrue(wide <= table.getWidth() - 1.5, letters + ": " + wide + " in " + table.getWidth());
                table.getScene().getWindow().hide();
            }
            return null;
        });
    }

    private static LabTable numbers(int rows) {
        return new LabTable(new PythonReport.Table("", List.of(new Column("Zahl", Kind.NUMBER, 0)), IntStream.range(0, rows).mapToObj(row -> List.<Object>of((long) row)).toList(), 0, 0, 0));
    }

    private static LabTable table() {
        return shown(new PythonReport.Table("Werte", List.of(new Column("Wert", Kind.TEXT, 0), new Column("Umsatz", Kind.NUMBER, 2),
                new Column("Stück", Kind.NUMBER, 0), new Column("gestiegen", Kind.FLAG, 0), new Column("Tag", Kind.TIME, 0)),
                List.of(Arrays.asList("Öl AG", 1234567.5, 2025L, true, "31.12.2025"), Arrays.asList("Zink SE", null, 12000L, false, "02.01.2026"),
                        Arrays.asList("Ähre KG", -3.25, 7L, true, "05.11.2024")), 1, 0, 0), 800);
    }

    private static LabTable shown(PythonReport.Table table, double width) {
        LabTable view = new LabTable(table);
        Stage stage = new Stage();
        VBox root = new VBox(view);
        root.getStyleClass().add("lab");
        stage.setScene(new Scene(root, width, 300));
        ThemeManager.get().style(stage.getScene());
        stage.show();
        view.getScene().getRoot().applyCss();
        view.getScene().getRoot().layout();
        return view;
    }

    private static List<String> row(LabTable table, int row) {
        return table.lookupAll(".table-cell").stream().filter(node -> node instanceof TableCell<?, ?> cell && cell.getIndex() == row && cell.getText() != null)
                .map(node -> (TableCell<?, ?>) node).sorted((a, b) -> Double.compare(a.getLayoutX(), b.getLayoutX())).map(TableCell::getText).toList();
    }

    private static List<Object> sorted(LabTable table, int column) {
        table.getSortOrder().setAll(List.of(table.getColumns().get(column)));
        table.getColumns().get(column).setSortType(TableColumn.SortType.ASCENDING);
        table.sort();
        return table.getItems().stream().map(row -> row.get(0)).toList();
    }

    private static void onFx(Callable<Void> action) throws Exception {
        FutureTask<Void> task = new FutureTask<>(action);
        Platform.runLater(task);
        try {
            task.get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }
}
