package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.domain.pullback.Pullback;
import com.aresstack.aitrader.domain.pullback.PullbackMark;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.ColumnMemory;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableRow;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * While the list fills, something new arrives every second or so. The rows stay and only say it: a table whose rows are
 * built anew each time stops the whole program for a moment, again and again.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PullbackTableTest {
    private static final PseudoClass UNSEEN = PseudoClass.getPseudoClass("unseen");
    private final List<String> emptied = new ArrayList<>();
    private Stage stage;
    private PullbackTable table;

    @BeforeEach void open() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        onFx(() -> {
            ColumnMemory.get().install(null);
            table = new PullbackTable(new ReasonWords(NewsInGerman.none()), new PullbackTable.Acts() {
                @Override public void dismiss(Pullback row) {
                }

                @Override public ContextMenu menu(Pullback row) {
                    return new ContextMenu();
                }
            });
            stage = new Stage();
            Scene scene = new Scene(new StackPane(table.view()), 1100, 420);
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            table.show(first(), false);
            stage.show();
            return null;
        });
        await("the rows are drawn", () -> names().equals(List.of("Demo A", "Demo B", "Demo C", "Demo D", "Demo E", "Demo F")));
        Thread.sleep(700);
        onFx(() -> {
            // A row that is built anew gives its content away before it gets it back, or is another row altogether.
            for (TableCell<?, ?> cell : cells()) cell.graphicProperty().addListener((observable, before, now) -> {
                if (now == null) emptied.add(((TableRow<?>) cell.getTableRow()).getIndex() + " " + cell.getTableColumn().getText());
            });
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            stage.close();
            return null;
        });
    }

    private static List<Pullback> first() {
        return List.of(Falls.fall("Demo A", -14), Falls.fall("Demo B", -12), Falls.fall("Demo C", -10), Falls.fall("Demo D", -8), Falls.fall("Demo E", -6), Falls.fall("Demo F", -4));
    }

    /** The rows that say something, from top to bottom. */
    private List<TableRow<?>> rows() {
        return drawn().stream().filter(row -> !row.isEmpty()).sorted(Comparator.comparingInt(TableRow::getIndex)).toList();
    }

    /** These and the empty ones below them. */
    private List<TableRow<?>> drawn() {
        List<TableRow<?>> rows = new ArrayList<>();
        for (Node node : table.view().lookupAll(".table-row-cell")) if (node instanceof TableRow<?> row) rows.add(row);
        return rows;
    }

    private List<TableCell<?, ?>> cells() {
        List<TableCell<?, ?>> cells = new ArrayList<>();
        for (TableRow<?> row : rows()) for (Node node : row.lookupAll(".table-cell")) if (node instanceof TableCell<?, ?> cell && cell.getGraphic() != null) cells.add(cell);
        return cells;
    }

    private List<String> names() throws Exception {
        return written(".stock-name");
    }

    /** What the rows say from top to bottom, on the labels with this style. */
    private List<String> written(String style) throws Exception {
        return onFx(() -> rows().stream().flatMap(row -> row.lookupAll(style).stream()).map(node -> ((Label) node).getText()).toList());
    }

    private static <T> Set<T> same(List<T> objects) {
        Set<T> set = Collections.newSetFromMap(new IdentityHashMap<>());
        set.addAll(objects);
        return set;
    }

    private void show(boolean hold, Pullback... falls) throws Exception {
        onFx(() -> {
            table.show(List.of(falls), hold);
            return null;
        });
        Thread.sleep(700);
    }

    @Test void newFiguresAreWrittenIntoTheRowsThatStandThere() throws Exception {
        Set<TableRow<?>> before = onFx(() -> same(rows()));
        Pullback seen = Falls.marked(Falls.fall("Demo B", -12.5), PullbackMark.Kind.SEEN);
        show(false, Falls.fall("Demo A", -14), seen, Falls.fall("Demo C", -10), Falls.fall("Demo D", -8), Falls.fall("Demo E", -6), Falls.fall("Demo F", -4));
        assertEquals("−12,5 %", written(".move").get(1).replace('\u00A0', ' '));
        assertFalse(onFx(() -> rows().get(1).getPseudoClassStates().contains(UNSEEN)), "somebody has looked at it");
        assertTrue(onFx(() -> rows().get(2).getPseudoClassStates().contains(UNSEEN)));
        assertEquals(seen, onFx(() -> table.rows().get(1)));

        // Another order, one that has recovered and one that has just fallen.
        show(false, Falls.fall("Demo E", -16), Falls.fall("Demo A", -14), Falls.fall("Demo G", -13), seen, Falls.fall("Demo C", -10), Falls.fall("Demo F", -4));
        assertEquals(List.of("Demo E", "Demo A", "Demo G", "Demo B", "Demo C", "Demo F"), names());
        assertEquals(List.of("−16,0 %", "−14,0 %", "−13,0 %", "−12,5 %", "−10,0 %", "−4,0 %"), written(".move").stream().map(text -> text.replace('\u00A0', ' ')).toList());
        assertEquals(before, onFx(() -> same(rows())), "the rows are still the same ones");
        assertEquals(List.of(), emptied, "and none of them gave its content away in between");
    }

    @Test void whileTheUserPointsAtTheRowsNoneMoves() throws Exception {
        onFx(() -> {
            table.view().getSelectionModel().select(3);
            return null;
        });
        show(true, Falls.fall("Demo F", -20), Falls.fall("Demo A", -14), Falls.fall("Demo B", -12), Falls.fall("Demo C", -10), Falls.fall("Demo D", -8.4), Falls.fall("Demo E", -6));
        assertEquals(List.of("Demo A", "Demo B", "Demo C", "Demo D", "Demo E", "Demo F"), names());
        assertEquals("Demo D", onFx(() -> table.view().getSelectionModel().getSelectedItem().getValue().stock().name()));
        assertEquals(-8.4, onFx(() -> table.view().getSelectionModel().getSelectedItem().getValue().drop().percent()), "the marked row tells the present figures");
    }

    @Test void whereColumnsHaveToLeaveTheRowsStayAndNothingIsScrolledSideways() throws Exception {
        Set<TableRow<?>> before = onFx(() -> same(drawn()));
        int columns = onFx(() -> table.view().getVisibleLeafColumns().size());
        onFx(() -> {
            stage.setWidth(560);
            return null;
        });
        await("columns leave", () -> onFx(() -> table.view().getVisibleLeafColumns().size() < columns));
        Thread.sleep(700);
        assertFalse(onFx(() -> table.view().lookupAll(".scroll-bar").stream().anyMatch(node -> node instanceof ScrollBar bar && bar.getOrientation() == Orientation.HORIZONTAL && bar.isVisible())));
        assertEquals(before, onFx(() -> same(drawn())), "no row was made anew");
        assertEquals(List.of("Demo A", "Demo B", "Demo C", "Demo D", "Demo E", "Demo F"), names());
    }
}
