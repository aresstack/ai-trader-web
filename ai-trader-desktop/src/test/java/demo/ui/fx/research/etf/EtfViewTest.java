package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.analysis.research.etf.EtfVariants.Variant;
import com.aresstack.aitrader.analysis.research.etf.FundCourse.Span;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import demo.ui.fx.Theme;
import demo.ui.fx.research.etf.EtfDesk.Fund;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.research.screener.ViewMemory;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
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
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The ETF window as somebody uses it, on the invented funds of the demo mode. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EtfViewTest {
    private static final String WORLD = isin("Demo MSCI World UCITS ETF thesaurierend"), ALL_WORLD = isin("Muster All-World UCITS ETF thesaurierend"),
            HEDGED = isin("Demo MSCI World EUR Hedged UCITS ETF thesaurierend"), PAYING = isin("Demo MSCI World UCITS ETF ausschüttend"),
            SWAP = isin("Demo MSCI World Swap UCITS ETF thesaurierend"), GOLD = isin("Demo Physical Gold ETC");

    private final List<AutoCloseable> open = new ArrayList<>();
    private DemoMarkets demo;
    private FxWorkspace workspace;
    private EtfDesk desk;
    private Stage stage;

    private static String isin(String name) {
        return DemoEtfs.catalog().all().stream().filter(fund -> fund.name().equals(name)).findFirst().orElseThrow().isin();
    }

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

    private EtfView view(Path folder, double width, double height) throws Exception {
        demo = DemoMarkets.open(DemoMarkets.EVENING);
        workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        desk = EtfFixtures.desk(demo, folder);
        return window("window", width, height);
    }

    private EtfView window(String panelId, double width, double height) throws Exception {
        ViewMemory memory = demo.services.find(ViewMemory.class).orElseThrow();
        EtfView view = fx(() -> {
            EtfView created = new EtfView(demo.context, workspace, desk, memory, panelId);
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
        await("the chart", () -> !view.chart().lines().isEmpty());
        return view;
    }

    private static List<String> listed(EtfView view) {
        return view.table().getItems().stream().map(Fund::isin).toList();
    }

    private static List<String> compared(EtfView view) {
        return view.comparison().shown().funds().stream().map(one -> one.fund().isin()).toList();
    }

    private static List<String> line(EtfView view, String name) {
        return view.comparison().lines().stream().map(FundCompare.Line::cells).filter(cells -> cells.getFirst().equals(name)).findFirst()
                .orElseThrow(() -> new AssertionError(name + " in " + view.comparison().lines().stream().map(line -> line.cells().getFirst()).toList()));
    }

    /** Chooses an entry of a drop-down as a click does. */
    private static void pick(EtfView view, String menu, String label) throws Exception {
        fx(() -> {
            ((ChoiceMenu<?>) view.lookup(menu)).getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow(() -> new AssertionError(label + " in " + menu)).fire();
            return null;
        });
    }

    private static void press(Callable<Boolean> pick) throws Exception {
        assertTrue(fx(pick));
    }

    @Test void itOpensWithTheFundsOfTheWorldThreeOfWhichAreComparedAtOnce(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        fx(() -> {
            assertEquals(EtfView.Mode.WIDE, view.mode());
            assertEquals(EtfArea.WORLD, view.area());
            assertEquals("Welt", view.list().getSelectionModel().getSelectedItem().label());
            assertEquals(7, view.table().getItems().size());
            assertEquals(WORLD, listed(view).getFirst(), "the largest first");
            assertEquals(List.of(WORLD, ALL_WORLD, HEDGED), compared(view), "other indexes, the same use of the earnings");
            assertFalse(view.chart().lines().isEmpty());
            return null;
        });
        await("ten years of prices", () -> line(view, "5 Jahre").stream().skip(1).allMatch(cell -> cell.endsWith(" %")));
        fx(() -> {
            assertEquals(List.of("Kosten im Jahr", "0,20 %", "0,19 %", "0,39 %"), line(view, "Kosten im Jahr"));
            assertTrue(line(view, "Zum Index").get(1).startsWith("≈ "), "estimated from the funds that follow it");
            assertEquals(4, line(view, "Zusammen").size());
            // The cheapest and the largest are bold; where all are the same nothing is.
            List<String> best = view.comparison().lookupAll(".fund-best").stream().map(node -> ((Label) node).getText()).toList();
            assertTrue(best.contains("0,19 %") && !best.contains("0,20 %"), best.toString());
            assertEquals("", DemoMarkets.picked(workspace), "opening the window changes no other one");
            return null;
        });
    }

    @Test void whatIsTickedStandsBesideTheSelectedFundAndSurvivesAnotherArea(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        fx(() -> {
            view.tick(SWAP, true);
            view.tick(PAYING, true);
            assertEquals(List.of(WORLD, SWAP, PAYING), compared(view));
            assertEquals("ohne Ausschüttungen", view.chart().note(), "a fund that pays out loses the payout from its price");
            view.choose(EtfArea.GOLD);
            return null;
        });
        await("the gold funds", () -> listed(view).contains(GOLD) && view.chart().lines().percent().length == 3);
        fx(() -> {
            assertEquals(List.of(GOLD, SWAP, PAYING), compared(view), "something else beside the same two");
            view.comparison().lookupAll(".fund-remove").stream().map(Node::getAccessibleText).forEach(name -> assertTrue(name == null || !name.isEmpty()));
            view.options().getFirst().fire();
            assertFalse(compared(view).contains(SWAP), "back to what the window suggests");
            assertTrue(view.options().getFirst().isDisable(), "nothing is ticked any more");
            return null;
        });
    }

    @Test void pickingAFundLeadsTheLinkedWindowsToIt(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        press(() -> view.table().pick(ALL_WORLD));
        assertEquals(ALL_WORLD, fx(() -> view.lineup().selected()));
        Thread.sleep(400);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "a click only marks the fund and shows it beside the list");
        enter(view);
        await("the linked windows", () -> ALL_WORLD.equals(DemoMarkets.picked(workspace)));
        press(() -> view.table().pick(SWAP));
        Thread.sleep(400);
        assertEquals(SWAP, fx(() -> view.lineup().selected()), "looking on through the list is not led back to the fund the others show");
        assertEquals(ALL_WORLD, fx(() -> DemoMarkets.picked(workspace)));
    }

    /** Passes the marked fund on to the other windows, as a double click does. */
    private static void enter(EtfView view) throws Exception {
        fx(() -> {
            view.table().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
    }

    @Test void itShowsAnEtfPickedElsewhereAndStaysWhereItIsForAShare(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        workspace.execute(WorkspaceCommand.SelectInstrument.byId(null, demo.instrument(GOLD).id())).get(20, TimeUnit.SECONDS);
        await("the gold fund among its like", () -> GOLD.equals(view.lineup().selected()) && view.area() == EtfArea.GOLD);
        workspace.execute(WorkspaceCommand.SelectInstrument.byId(null, demo.instrument("Demo Industrie AG").id())).get(20, TimeUnit.SECONDS);
        Thread.sleep(500);
        assertEquals(GOLD, fx(() -> view.lineup().selected()));
    }

    @Test void searchingLooksInAllAreasAndEndsWhereItBegan(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        fx(() -> {
            view.search().setText("gold");
            assertEquals(2, view.table().getItems().size());
            assertTrue(view.list().getSelectionModel().isEmpty(), "no area while something is searched for");
            return null;
        });
        await("the course of the first hit", () -> compared(view).contains(GOLD) && !view.chart().lines().isEmpty());
        fx(() -> {
            view.search().setText("Gibt es nicht");
            return null;
        });
        await("the broker's answer", () -> view.table().getItems().isEmpty() && "Kein ETF gefunden.".equals(view.empty().text()));
        fx(() -> {
            view.search().setText("");
            assertEquals(EtfArea.WORLD, view.area());
            assertEquals(7, view.table().getItems().size());
            assertEquals("Welt", view.list().getSelectionModel().getSelectedItem().label());
            return null;
        });
    }

    @Test void filtersNarrowTheListAndHideNothingOnceTheyAreSwitchedOff(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        pick(view, "#etf-paying", "Ausschüttend");
        fx(() -> {
            assertTrue(view.table().getItems().stream().allMatch(fund -> fund.about().distribution() == Distribution.DISTRIBUTING));
            assertFalse(view.filters().isVisible(), "the second level is opened on demand");
            view.narrow().fire();
            assertTrue(view.filters().isVisible());
            return null;
        });
        pick(view, "#etf-paying", "Alle ETFs");
        pick(view, "#etf-filter-charges", "bis 0,10 %");
        fx(() -> {
            assertEquals(1, view.table().getItems().size());
            return null;
        });
        pick(view, "#etf-filter-swap", "Nur mit Swap");
        fx(() -> {
            assertTrue(view.table().getItems().isEmpty());
            assertEquals("Kein ETF passt zu den Filtern.", view.empty().text());
            view.narrow().fire();
            assertEquals(7, view.table().getItems().size());
            return null;
        });
    }

    @Test void aLongerTimeAppliesToAllLines(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        await("ten years of prices", () -> line(view, "5 Jahre").get(1).endsWith(" %"));
        int year = fx(() -> view.chart().lines().days().length);
        pick(view, "#etf-span", Span.FIVE_YEARS.label());
        assertTrue(fx(() -> view.chart().lines().days().length) > 4 * year);
        assertEquals("", fx(() -> view.chart().note()));
    }

    @Test void theCostsOfAPurchaseFoldOutAndFollowTheAmount(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 900);
        fx(() -> {
            view.purchase().setExpanded(true);
            return null;
        });
        await("the venues", () -> !view.purchase().table().getItems().isEmpty() && view.purchase().table().getItems().getFirst().costs().isPresent());
        String few = fx(() -> pieces(view));
        fx(() -> {
            assertEquals("Kaufkosten: Demo MSCI World", view.purchase().getText());
            view.purchase().amount().setText("10.000");
            view.purchase().amount().fireEvent(new ActionEvent());
            return null;
        });
        await("more pieces for more money", () -> !few.equals(pieces(view)));
        press(() -> view.table().pick(ALL_WORLD));
        await("the other fund", () -> view.purchase().getText().endsWith("Muster All-World") && !view.purchase().table().getItems().isEmpty());
    }

    private static String pieces(EtfView view) {
        return view.purchase().table().getItems().stream().findFirst().flatMap(Variant::costs).map(costs -> costs.quantity().toPlainString()).orElse("");
    }

    @Test void aCompanyInsideLeadsToItsChart(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 900);
        fx(() -> {
            view.comparison().lookupAll(".fund-company").stream().map(Hyperlink.class::cast).findFirst().orElseThrow().fire();
            return null;
        });
        await("the company in the linked windows", () -> !DemoMarkets.picked(workspace).isEmpty());
    }

    @Test void aNarrowWindowPutsTheListAboveAndAWindowComesBackAsItWas(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        fx(() -> {
            view.choose(EtfArea.USA);
            return null;
        });
        await("the American funds", () -> !view.chart().lines().isEmpty() && view.area() == EtfArea.USA);
        String second = fx(() -> listed(view).get(1)), third = fx(() -> listed(view).get(2));
        press(() -> view.table().pick(second));
        fx(() -> {
            view.tick(third, true);
            view.close();
            return null;
        });

        EtfView again = window("window", 480, 640);
        fx(() -> {
            assertEquals(EtfView.Mode.NARROW, again.mode());
            assertEquals(EtfArea.USA, again.area());
            assertEquals("USA", again.areas().getValue().label());
            assertEquals(second, again.table().selected().orElseThrow().isin());
            assertEquals(List.of(second, third), compared(again));
            List<String> columns = again.table().getVisibleLeafColumns().stream().map(column -> column.getId()).toList();
            assertTrue(columns.containsAll(List.of("fund-name", "fund-charges")), columns.toString());
            for (Node name : again.comparison().heads().lookupAll(".fund-name")) {
                Label label = (Label) name;
                assertTrue(label.getHeight() + 0.5 >= label.prefHeight(label.getWidth()), label.getText() + " is cut");
            }
            return null;
        });
    }

    @Test void noFigureOfFourFundsIsCutHoweverNarrowTheWindowIs(@TempDir Path folder) throws Exception {
        EtfView view = view(folder, 1200, 700);
        fx(() -> {
            for (String isin : List.of(SWAP, PAYING, HEDGED)) view.tick(isin, true);
            assertEquals(4, compared(view).size());
            return null;
        });
        await("ten years of prices", () -> line(view, "3 Jahre").stream().skip(1).allMatch(cell -> cell.endsWith(" %")));
        for (double width : new double[] {1200, 900, 760, 460}) {
            fx(() -> {
                stage.setWidth(width);
                return null;
            });
            await("the new width", () -> Math.abs(view.getWidth() - width) < 1);
            fx(() -> {
                view.applyCss();
                view.layout();
                assertEquals(5, line(view, "Größe").size(), "the name and four figures, wherever they stand");
                List<Node> texts = new ArrayList<>(view.comparison().lookupAll(".fund-figure"));
                texts.addAll(view.comparison().lookupAll(".fund-line"));
                for (Node node : texts) {
                    Labeled text = (Labeled) node;
                    assertTrue(text.isWrapText() ? text.getHeight() + 0.5 >= text.prefHeight(text.getWidth()) : text.getWidth() + 0.5 >= text.prefWidth(-1),
                            text.getText() + " is cut in a window of " + width);
                }
                return null;
            });
        }
    }

    @Test void withoutAConnectionTheListIsThereAndSaysWhatIsMissing(@TempDir Path folder) throws Exception {
        demo = new DemoMarkets(DemoMarkets.EVENING, null, null, false);
        desk = EtfFixtures.desk(demo, folder);
        workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        ViewMemory memory = demo.services.find(ViewMemory.class).orElseThrow();
        EtfView view = fx(() -> new EtfView(demo.context, workspace, desk, memory, "window"));
        open.add(view);
        fx(() -> {
            assertEquals(7, view.table().getItems().size());
            assertTrue(view.chart().empty().isVisible());
            assertTrue(view.options().stream().map(MenuItem::getText).anyMatch("Auswahl zum Vergleich aufheben"::equals));
            return null;
        });
    }
}
