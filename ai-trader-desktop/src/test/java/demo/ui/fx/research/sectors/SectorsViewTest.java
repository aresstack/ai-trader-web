package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.analysis.research.sectors.Period;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Level;
import com.aresstack.aitrader.analysis.research.sectors.SectorTree.Row;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.Theme;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.research.screener.StockChart.Range;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TreeItem;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window of the sectors as somebody uses it, on the invented American market. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SectorsViewTest {
    private final List<AutoCloseable> open = new ArrayList<>();
    private DemoMarkets demo;
    private FxWorkspace workspace;
    private SectorDesk desk;
    private Stage stage;

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    @AfterEach void tidy() throws Exception {
        for (AutoCloseable view : open) fx(() -> {
            view.close();
            return null;
        });
        if (stage != null) fx(() -> {
            stage.hide();
            return null;
        });
        if (demo != null) demo.close();
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < until, "waited in vain for " + what);
            Thread.sleep(25);
        }
    }

    /** A window on the American market with its sectors on screen. */
    private SectorsView view(Path folder, double width, double height) throws Exception {
        demo = DemoMarkets.open(DemoMarkets.EVENING);
        workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        desk = new SectorDesk(demo.desk(), DemoEtfs.sectorFunds(), demo.worker, kind -> null,
                isin -> demo.overview.findInstruments(isin).instruments().stream().filter(found -> isin.equals(found.isin())).findFirst());
        return window("window", width, height);
    }

    private SectorsView window(String panelId, double width, double height) throws Exception {
        ViewMemory memory = demo.services.find(ViewMemory.class).orElseThrow();
        memory.window(panelId).put("market", DemoMarkets.US);
        SectorsView view = fx(() -> {
            SectorsView created = new SectorsView(demo.context, workspace, desk, memory, panelId);
            Scene scene = new Scene(created, width, height);
            Theme.METAL.apply(scene);
            if (stage == null) stage = new Stage();
            stage.setScene(scene);
            stage.show();
            stage.setWidth(width);
            stage.setHeight(height);
            return created;
        });
        open.add(view);
        await("the sectors", () -> view.tree() != null && view.group().chart().course() != null);
        return view;
    }

    private static List<Row> rows(SectorsView view) {
        return view.table().getRoot().getChildren().stream().map(TreeItem::getValue).toList();
    }

    /** Chooses an entry of a drop-down as a click does. */
    private static void pick(ChoiceMenu<?> menu, String label) {
        menu.getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow(() -> new AssertionError(label + " in " + menu.getId())).fire();
    }

    private static void enter(SectorsView view) throws Exception {
        fx(() -> {
            view.table().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
    }

    /** Selects a row as a click does. */
    private static void click(SectorsView view, String... path) throws Exception {
        fx(() -> {
            TreeItem<Row> item = view.table().getRoot();
            for (String name : path) {
                TreeItem<Row> parent = item;
                item = parent.getChildren().stream().filter(child -> child.getValue().name().equals(name)).findFirst()
                        .orElseThrow(() -> new AssertionError(name + " in " + parent.getChildren().stream().map(child -> child.getValue().name()).toList()));
                item.setExpanded(true);
            }
            view.table().getSelectionModel().select(item);
            return null;
        });
    }

    @Test void itOpensWithEverySectorTheStrongestFirstAndItsCourseBesideIt(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        fx(() -> {
            List<Row> rows = rows(view);
            assertEquals(Level.MARKET, rows.getFirst().level(), "the market is the measure and stands on top");
            assertEquals(12, rows.size(), "eleven sectors below the market");
            for (int i = 2; i < rows.size(); i++) assertTrue(rows.get(i - 1).lead(Period.MONTH) >= rows.get(i).lead(Period.MONTH), "by the lead over the last month");
            assertEquals(rows.get(1), view.group().shown(), "the strongest one is looked at");
            assertTrue(view.group().isVisible() && !view.stock().isVisible());
            GroupChart.Course course = view.group().chart().course();
            assertEquals(rows.get(1).name(), course.name());
            assertEquals("Demo-US-Index", course.against());
            assertEquals(rows.get(1).change(Period.QUARTER), course.last(), 0.01, "the line ends where the list says");
            assertEquals(rows.getFirst().change(Period.QUARTER), course.lastOfMarket(), 0.01);
            return null;
        });
        // A fund for the sector is offered by its name, and the short lists name what drives it.
        fx(() -> {
            assertTrue(view.group().fund().name().contains(view.group().shown().name()), view.group().fund().name());
            assertTrue(view.group().best().entries().getFirst().change() >= view.group().worst().entries().getFirst().change());
            return null;
        });
    }

    @Test void aSectorOpensDownToTheShareWhichAllLinkedWindowsThenShow(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "opening the window changes no other one");
        click(view, "Technologie", "Halbleiter");
        assertEquals("Halbleiter", fx(() -> view.group().shown().name()));
        Row share = fx(() -> view.group().shown().rows().getFirst());
        click(view, "Technologie", "Halbleiter", share.name());
        assertTrue(fx(() -> view.stock().isVisible() && !view.group().isVisible()));
        assertEquals(share.key(), fx(() -> view.stock().shown().isin()));
        // The share, its industry, its sector and the market, each over four periods.
        assertEquals(List.of(share.name(), "Halbleiter", "Technologie", "Demo-US-Index"), fx(() -> view.compared().getChildren().stream()
                .filter(node -> node.getStyleClass().contains("period-main") || node.getStyleClass().contains("period-name"))
                .map(node -> ((javafx.scene.control.Label) node).getText()).toList()));
        Thread.sleep(400);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "a click only marks the share, as walking through the rows with the arrow keys does");
        enter(view);
        await("the linked windows", () -> share.key().equals(DemoMarkets.picked(workspace)));
        // A sector has nothing the other windows could show: they stay with the share.
        click(view, "Energie");
        enter(view);
        Thread.sleep(400);
        assertEquals(share.key(), fx(() -> DemoMarkets.picked(workspace)));
    }

    @Test void aShareInAShortListLeadsToItsRowAndThePeriodAppliesToAll(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        click(view, "Technologie");
        fx(() -> {
            pick(view.group().range(), Range.MONTH.label());
            return null;
        });
        await("the course of a month", () -> view.group().shown().name().equals("Technologie") && view.group().chart().course().days().size() == Period.MONTH.sessions() + 1);
        Ranking.Entry best = fx(() -> view.group().best().entries().getFirst());
        assertEquals(best.change(), fx(() -> view.tree().find(best.key()).orElseThrow().change(Period.MONTH)), 0.01, "over the same period as the course");
        fx(() -> {
            view.group().best().getChildren().stream().filter(Hyperlink.class::isInstance).map(Hyperlink.class::cast).findFirst().orElseThrow().fire();
            return null;
        });
        assertEquals(best.key(), fx(() -> view.table().selected().orElseThrow().key()));
        enter(view);
        await("the linked windows", () -> best.key().equals(DemoMarkets.picked(workspace)));
    }

    @Test void itFollowsTheShareTheUserIsBusyWithToItsSector(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        Row share = fx(() -> view.tree().sectors().stream().filter(sector -> sector != view.group().shown() && sector.sector().isPresent()).findFirst().orElseThrow()
                .stocks().stream().map(stock -> view.tree().find(stock.isin()).orElseThrow()).findFirst().orElseThrow());
        String id = share.stock().orElseThrow().instrumentId();
        workspace.execute(WorkspaceCommand.SelectInstrument.byId(null, id)).get(20, TimeUnit.SECONDS);
        String sector = share.sector().orElseThrow().label();
        await("the sector of the share", () -> view.group().shown().name().equals(sector));
        // It stands beside its sector, so one sees whether it moves alone.
        assertTrue(fx(() -> view.group().periods().getChildren().stream().anyMatch(node -> node instanceof javafx.scene.control.Label label && share.name().equals(label.getText()))));
    }

    @Test void theMarketStaysOnTopHoweverItIsSortedAndWhatIsOpenStaysOpen(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        click(view, "Technologie");
        fx(() -> {
            TreeTableColumn<Row, ?> name = view.table().getColumns().getFirst();
            name.setSortType(TreeTableColumn.SortType.ASCENDING);
            view.table().getSortOrder().setAll(List.of(name));
            return null;
        });
        fx(() -> {
            List<Row> rows = rows(view);
            assertEquals(Level.MARKET, rows.getFirst().level());
            assertEquals("Basiskonsum", rows.get(1).name());
            assertEquals("Technologie", view.table().selected().orElseThrow().name());
            assertTrue(view.table().opened());
            MenuItem close = view.options().getFirst();
            assertEquals("Alle Branchen zuklappen", close.getText());
            close.fire();
            assertFalse(view.table().opened());
            assertTrue(view.options().getFirst().isDisable(), "nothing is open any more");
            return null;
        });
    }

    @Test void theSearchOfTheProgramAndTheMapLeadToASector(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        SectorDesk leading = new SectorDesk(demo.desk(), DemoEtfs.sectorFunds(), demo.worker, kind -> kind == PanelKind.SECTORS ? "window" : null, isin -> Optional.empty());
        leading.follow("window", view::look);
        leading.open(PanelKind.SECTORS, new SectorDesk.Request(null, "TECHNOLOGY/Halbleiter"));
        await("the industry", () -> "TECHNOLOGY/Halbleiter".equals(view.table().selected().map(Row::key).orElse("")));
        // Another market has other industries: what does not exist there falls back to its sector.
        leading.open(PanelKind.SECTORS, new SectorDesk.Request(DemoMarkets.GERMAN, "INDUSTRIALS/Gibt es nicht"));
        await("the sector of the other market", () -> view.tree() != null && view.tree().facts().code().equals(DemoMarkets.GERMAN) && "INDUSTRIALS".equals(view.table().selected().map(Row::key).orElse("")));
    }

    @Test void aWindowComesBackWithTheRowItShowedAndANarrowOneKeepsNameAndNumbers(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        click(view, "Energie");
        await("the sector", () -> view.group().shown().name().equals("Energie"));
        SectorsView again = window("window", 330, 380);
        assertEquals("Energie", fx(() -> again.table().selected().orElseThrow().name()));
        fx(() -> {
            assertTrue(again.table().getVisibleLeafColumns().size() >= 2, "a name and at least one number");
            assertEquals("sector-name", again.table().getVisibleLeafColumns().getFirst().getId());
            return null;
        });
    }

    @Test void theFundOfASectorIsAskedForWhenItIsClicked(@TempDir Path folder) throws Exception {
        SectorsView view = view(folder, 1100, 640);
        String isin = fx(() -> view.group().fund().isin());
        Instrument fund = desk.instrument(fx(() -> view.group().fund())).get(20, TimeUnit.SECONDS).orElseThrow();
        assertEquals(isin, fund.isin());
        fx(() -> {
            ((Hyperlink) view.lookup("#sector-fund")).fire();
            return null;
        });
        await("the chart of the fund", () -> isin.equals(DemoMarkets.picked(workspace)));
    }
}
