package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.PositionValuation;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.TableColumns;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.paint.Paint;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Every figure of a position can be reached in a narrow depot window, and a loss is red in the chosen row, too. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DepotTableTest {
    @TempDir Path home;

    @Test void nothingLeavesANarrowDepotAndTheChosenRowKeepsItsColours() throws Exception {
        Theme before = ThemeManager.get().theme();
        try (DemoDesk desk = DemoDesk.open(home)) {
            PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
            onFx(() -> {
                desk.stage().setWidth(1366);
                desk.stage().setHeight(768);
                practice.choose(practice.broker().ownAccounts().getFirst());
                return null;
            });
            desk.application().workspaces().execute(new WorkspaceCommand.ActivatePerspective("portfolio"));
            await("the depot shows its positions", () -> onFx(() -> control("portfolio-positions", TableView.class).isPresent()
                    && depot().getItems().size() == 4 && cell(0, "G/V") != null));
            // The columns about warrants come once the depot knows that there is one.
            await("every column has come", () -> onFx(() -> column("Kurs Basiswert").isVisible() && column("Abstand").isVisible() && cell(3, "G/V") != null));
            Thread.sleep(500);
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                onFx(() -> {
                    ThemeManager.get().preview(theme);
                    depot().getSelectionModel().clearSelection();
                    return null;
                });
                Thread.sleep(500);
                for (int row = 0; row < 4; row++) {
                    int at = row;
                    List<Paint> plain = onFx(() -> colours(at));
                    onFx(() -> {
                        depot().getSelectionModel().clearAndSelect(at);
                        return null;
                    });
                    Thread.sleep(150);
                    assertEquals(plain, onFx(() -> colours(at)), theme + ", row " + at);
                    assertNotEquals(onFx(() -> cell(at, "Menge").getTextFill()), plain.getFirst(), theme + ", row " + at);
                }
                desk.shot("depot-table-chosen-" + theme.name().toLowerCase(Locale.ROOT) + ".png");
            }

            // Narrow: every column that is switched on is there, the names have become numbers, the rest is scrolled.
            onFx(() -> {
                depot().setMaxWidth(560);
                return null;
            });
            Thread.sleep(700);
            onFx(() -> {
                TableColumns columns = TableColumns.on(depot());
                for (TableColumn<PositionValuation, ?> column : depot().getColumns()) assertEquals(columns.isWanted(column), column.isVisible(), column.getText());
                assertTrue(columns.items().stream().noneMatch(item -> item.getText() != null && item.getText().contains("kein Platz")));
                double total = depot().getVisibleLeafColumns().stream().mapToDouble(TableColumn::getWidth).sum();
                assertTrue(total > 700, "wider than the window: " + total);
                assertEquals("Einstand", depot().getVisibleLeafColumn(2).getText());
                String code = depot().getItems().getFirst().instrument().wkn();
                assertEquals(code, cell(0, "WKN").getText());
                assertTrue(((TableRow<?>) cell(0, "WKN").getTableRow()).getTooltip().getText().contains(depot().getItems().getFirst().displayName()));
                assertTrue(bar().isVisible());
                bar().setValue(bar().getMax());
                return null;
            });
            Thread.sleep(300);
            desk.shot("depot-table-scrolled.png");
            onFx(() -> {
                Node name = cell(0, "WKN"), last = cell(0, "Währung");
                double left = depot().localToScene(0, 0).getX();
                assertEquals(left, name.localToScene(0, 0).getX(), 2, "the name stands still");
                assertTrue(last.localToScene(last.getBoundsInLocal()).getMaxX() <= left + 562, "the last column is reached");
                return null;
            });
            onFx(() -> {
                depot().setMaxWidth(Double.MAX_VALUE);
                desk.stage().setWidth(1920);
                assertTrue(TableColumns.on(depot()).items().stream().filter(item -> "WKN".equals(item.getText().split(" ")[0])).findFirst().orElseThrow().isDisable(),
                        "without it nobody knew what the rows are about");
                for (TableColumn<PositionValuation, ?> column : List.copyOf(depot().getColumns())) {
                    if (column.getText().equals("Name")) TableColumns.on(depot()).choose(true, column);
                    if (List.of("Kurszeit", "Bewertet zu", "Währung", "Einstandswert", "Heute", "Verlauf", "Anteil", "Basiswert", "Kurs Basiswert", "Gewinnschwelle", "Restlaufzeit",
                            "Zeitwert je Tag", "Abstand").contains(column.getText())) TableColumns.on(depot()).choose(false, column);
                }
                desk.context().accountOverview().select(TradingFixtures.ACCOUNT);
                return null;
            });
            await("a warrant is called by what it is", () -> onFx(() -> !depot().getItems().isEmpty() && depot().lookupAll(".table-cell").stream()
                    .anyMatch(node -> node instanceof TableCell<?, ?> cell && cell.getText() != null && cell.getText().contains("auf Demo Industrie"))));
            Thread.sleep(500);
            desk.shot("depot-table-warrants.png");
            assertTrue(onFx(() -> column("WKN").isVisible() && column("Name").isVisible()), "there is room for both");
            onFx(() -> {
                depot().setMaxWidth(420);
                return null;
            });
            Thread.sleep(500);
            assertTrue(onFx(() -> column("WKN").isVisible() && !column("Name").isVisible() && column("Einstand").isVisible()), "the shortest stays, and every figure");
            onFx(() -> {
                TableColumns.on(depot()).choose(false, column("WKN"));
                TableColumns.on(depot()).choose(false, column("Name"));
                return null;
            });
            Thread.sleep(300);
            assertTrue(onFx(() -> !column("WKN").isVisible() && column("Name").isVisible()), "the last one stays");
            onFx(() -> {
                depot().setMaxWidth(Double.MAX_VALUE);
                return null;
            });
            Thread.sleep(500);
            assertFalse(onFx(() -> bar().isVisible()), "everything has room, nothing to scroll");
        } finally {
            onFx(() -> {
                ThemeManager.get().preview(before);
                return null;
            });
        }
    }

    private static List<Paint> colours(int row) {
        return List.of(cell(row, "G/V").getTextFill(), cell(row, "G/V %").getTextFill());
    }

    @SuppressWarnings("unchecked")
    private static TableView<PositionValuation> depot() {
        return (TableView<PositionValuation>) control("portfolio-positions", TableView.class).orElseThrow();
    }

    private static TableColumn<PositionValuation, ?> column(String title) {
        return depot().getColumns().stream().filter(column -> title.equals(column.getText())).findFirst().orElseThrow();
    }

    private static ScrollBar bar() {
        return depot().lookupAll(".scroll-bar").stream().map(ScrollBar.class::cast).filter(bar -> bar.getOrientation() == Orientation.HORIZONTAL).findFirst().orElseThrow();
    }

    private static TableCell<?, ?> cell(int row, String title) {
        return depot().lookupAll(".table-cell").stream().map(node -> (TableCell<?, ?>) node)
                .filter(cell -> cell.getIndex() == row && cell.getTableRow() != null && cell.getTableRow().isVisible() && cell.getTableRow().getParent() != null
                        && cell.getTableColumn() != null && title.equals(cell.getTableColumn().getText())).findFirst().orElse(null);
    }
}
