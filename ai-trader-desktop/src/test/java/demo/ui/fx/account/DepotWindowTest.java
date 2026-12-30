package demo.ui.fx.account;

import com.aresstack.aitrader.application.depot.DepotCourse;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.BrokerOrder;
import com.aresstack.aitrader.domain.PositionValuation;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.OwnOrdersView;
import demo.ui.fx.PortfolioView;
import demo.ui.fx.Theme;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.Map;
import java.util.stream.IntStream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Depot and orders in the running demo: the day, the risk and the split of the depot, and how far each order still is. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
@SuppressWarnings("unchecked")
class DepotWindowTest {
    @TempDir
    Path home;

    @Test
    void theDepotSaysWhatTheDayDidAndWhereTheRiskIs() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            onFx(() -> {
                desk.stage().setWidth(1700);
                desk.stage().setHeight(1000);
                return null;
            });
            onFx(() -> desk.perspectives().execute(new WorkspaceCommand.ActivatePerspective("portfolio")));
            await("the depot is open", () -> onFx(() -> control("portfolio-view", PortfolioView.class).isPresent()));
            PortfolioView view = onFx(() -> control("portfolio-view", PortfolioView.class).orElseThrow());
            choose(desk, "DEMO-DEPOT-1");
            await("the day is known", () -> text(view, "portfolio-today").contains("%"));
            await("the warrants are worked out", () -> onFx(() -> cell(view, "DEMO06", "Restlaufzeit").endsWith("Tage")));
            await("the risk is told", () -> onFx(() -> !view.lookupAll(".risk-line").isEmpty()));
            // The state of a product and the table read the price of its share one after the other.
            await("the price behind the turbo is there", () -> onFx(() -> cell(view, "DEMO04", "Kurs Basiswert").contains("(")
                    && cell(view, "DEMO04", "Abstand").startsWith("Knock-out ")));
            onFx(() -> {
                assertEquals("17.500,40 EUR", ((Label) view.lookup("#portfolio-total")).getText());
                assertEquals("23 %", cell(view, "DEMOC1", "Anteil"));
                assertTrue(cell(view, "DEMOC1", "Abstand").startsWith("Stopp "), "the waiting order of the bank counts");
                assertTrue(cell(view, "DEMO04", "Abstand").startsWith("Knock-out "));
                assertEquals("Demo Industrie AG", cell(view, "DEMO04", "Basiswert"));
                assertTrue(cell(view, "DEMO04", "Kurs Basiswert").startsWith("101,95 ("));
                assertTrue(view.lookupAll(".risk-line").stream().map(Labeled.class::cast).anyMatch(line -> line.getText().contains("um 5 %")));
                return null;
            });
            Thread.sleep(1500);
            desk.shot("depot-bank");
            onFx(() -> {
                ThemeManager.get().select(Theme.METAL);
                return null;
            });
            String told = desk.call("depot_read", Map.of("part", "positions"));
            assertTrue(told.contains("Heute: -") && told.contains("um 5 %") && told.contains("Nach Basiswert: Demo Industrie AG 37 %"), told);
            onFx(() -> {
                ((ToggleButton) view.lookup("#portfolio-split")).setSelected(true);
                return null;
            });
            await("the split is shown", () -> onFx(() -> view.lookup("#depot-split") instanceof TableView<?> table && table.getItems().size() == 4));
            Thread.sleep(300);
            desk.shot("depot-split");
            onFx(() -> {
                ((ToggleButton) view.lookup("#portfolio-split")).setSelected(false);
                ThemeManager.get().select(Theme.DARK);
                return null;
            });
            choose(desk, "UEBUNG-1");
            await("the course is drawn", () -> onFx(() -> view.lookupAll("#depot-course").stream().anyMatch(Node::isVisible)));
            Thread.sleep(2500);
            onFx(() -> {
                // The demo's index has no history, so the second line gets one here.
                CourseView course = (CourseView) view.lookupAll("#depot-course").stream().filter(Node::isVisible).findFirst().orElseThrow();
                course.show(IntStream.range(0, 20).mapToObj(day -> new DepotCourse.Point(LocalDate.of(2026, 2, 2).plusDays(day), Math.sin(day / 4.0) * 2, day / 10.0)).toList(), "DAX", "");
                assertEquals("DAX +1,9 %", ((Label) course.lookup("#depot-course-index")).getText());
                return null;
            });
            desk.shot("depot-practice");
        }
    }

    @Test
    void anOrderSaysHowFarItIsAndAllAreCancelledWithOneQuestion() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.ORDERS));
            await("the orders are open", () -> onFx(() -> control("own-orders", OwnOrdersView.class).isPresent()));
            OwnOrdersView view = onFx(() -> control("own-orders", OwnOrdersView.class).orElseThrow());
            TableView<BrokerOrder> table = onFx(() -> (TableView<BrokerOrder>) view.lookup("#own-orders-table"));
            choose(desk, "DEMO-DEPOT-1");
            await("the bank's orders are there", () -> onFx(() -> !table.getItems().isEmpty()));
            assertFalse(onFx(() -> view.lookup("#own-orders-cancel-all").isVisible()), "several at once only in practice");
            choose(desk, "UEBUNG-1");
            await("the distance is known", () -> onFx(() -> table.getItems().size() > 2 && states(table).startsWith("wartet, noch ")));
            await("all can be cancelled", () -> onFx(() -> view.lookup("#own-orders-cancel-all").isVisible()));
            desk.shot("orders");
        }
    }

    private static String states(TableView<BrokerOrder> table) {
        return table.getColumns().stream().filter(column -> column.getText().equals("Zustand")).findFirst().map(column -> String.valueOf(column.getCellData(0))).orElse("");
    }

    private static void choose(DemoDesk desk, String account) throws Exception {
        onFx(() -> {
            desk.context().accountOverview().select(new AccountId(account));
            return null;
        });
        await(account + " is there", () -> onFx(() -> desk.context().accountOverview().portfolioProperty().get() != null));
    }

    private static String text(PortfolioView view, String id) throws Exception {
        return onFx(() -> ((Label) view.lookup("#" + id)).getText());
    }

    private static String cell(PortfolioView view, String wkn, String title) {
        TableView<PositionValuation> table = (TableView<PositionValuation>) view.lookup("#portfolio-positions");
        for (PositionValuation row : table.getItems()) {
            if (row.instrument() == null || !wkn.equals(row.instrument().wkn())) continue;
            for (TableColumn<PositionValuation, ?> column : table.getVisibleLeafColumns()) if (column.getText().equals(title)) return String.valueOf(column.getCellData(row));
        }
        return "";
    }
}
