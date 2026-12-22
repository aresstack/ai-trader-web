package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.ReturnBasis;
import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;
import com.aresstack.aitrader.domain.research.sectors.SectorStock;
import java.nio.file.Files;
import java.math.BigDecimal;
import java.util.Map;
import java.util.ArrayList;
import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.research.sectors.MarketFocus;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.SectorBoards;
import com.aresstack.aitrader.application.research.sectors.SectorTable;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.research.ResearchSetup;
import demo.ui.fx.research.ResearchViews;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Sector comparison and market map as the feature installs them, shown as two tabs like in the
 * market overview, on the synthetic example universe: acceptance T08 (map and table select the
 * same stock, missing is not zero) and T14 (a failing source leaves the rest usable), plus the
 * focus both share.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BoardPanelTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T08:00:00Z"), ZoneId.of("Europe/Berlin"));

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    private record Fixture(ExecutorService worker, Stage stage, TabPane tabs, BoardPanel sectors, BoardPanel map,
                           ResearchServices services, ResearchViews views, MarketFocus focus) {
        void show(BoardPanel panel) {
            tabs.getSelectionModel().select(panel == sectors ? 1 : 2);
        }
    }

    /** Install the feature as the application does and put its two windows next to a stand-in for the index tab. */
    private static Fixture open(Path home, SectorBoardPort live, double width, double height) throws Exception {
        ExecutorService worker = Executors.newCachedThreadPool();
        ResearchServices services = new ResearchServices();
        ResearchViews views = new ResearchViews();
        services.provide(ResearchViews.class, views);
        if (live != null) services.provide(SectorBoardPort.class, live);
        DesktopContext context = new DesktopContext(null, null, null, null, null, null, ListingPreference.first(), worker);
        SectorsFeature.install(new ResearchSetup(new TradingEnvironment(TradingMode.DEMO, CLOCK, worker), home.resolve("research"),
                context, null, services, views));
        assertEquals(List.of(PanelKind.SECTORS, PanelKind.MARKET_MAP), views.overviewTabs(), "both become tabs of the market overview");
        return onFx(() -> {
            BoardPanel sectors = (BoardPanel) views.panel(PanelKind.SECTORS).orElseThrow()
                    .create(new PanelState("p1", PanelKind.SECTORS, null, null, 0, 0, false), context, null);
            BoardPanel map = (BoardPanel) views.panel(PanelKind.MARKET_MAP).orElseThrow()
                    .create(new PanelState("p2", PanelKind.MARKET_MAP, null, null, 0, 0, false), context, null);
            Label indexes = new Label("Indexbrowser");
            indexes.setId("index-browser-stub");
            TabPane tabs = new TabPane(new Tab("Indizes", indexes), new Tab("Branchen", sectors), new Tab("Marktkarte", map));
            Stage stage = new Stage();
            stage.setScene(new Scene(tabs, width, height));
            Theme.DARK.apply(stage.getScene());
            stage.show();
            MarketFocus focus = services.find(MarketModel.class).orElseThrow().focus();
            return new Fixture(worker, stage, tabs, sectors, map, services, views, focus);
        });
    }

    private static void close(Fixture fixture) throws Exception {
        onFx(() -> {
            fixture.sectors().close();
            fixture.map().close();
            fixture.stage().close();
            return null;
        });
        fixture.worker().shutdownNow();
        assertTrue(fixture.worker().awaitTermination(20, TimeUnit.SECONDS));
    }

    private static void showExample(Fixture fixture, BoardPanel panel) throws Exception {
        onFx(() -> {
            fixture.show(panel);
            fixture.focus().universe(DemoSectorBoard.UNIVERSE);
            return null;
        });
        await(() -> fx(() -> ((Label) panel.lookup("#market-board-status")).getText().contains("Demo-Universum")));
    }

    private static String text(Node root, String id) throws Exception {
        return onFx(() -> ((Label) root.lookup(id)).getText());
    }

    private static void run(Runnable action) throws Exception {
        onFx(() -> {
            action.run();
            return null;
        });
    }

    // ------------------------------------------------------------------------------------ T08

    @Test void t08_mapAndTableSelectTheSameStockAndMissingIsNotZero(@TempDir Path home) throws Exception {
        Fixture fixture = open(home, null, 1180, 860);
        BoardPanel panel = fixture.map();
        HeatMapView map = panel.map();
        try {
            showExample(fixture, panel);
            await(() -> fx(() -> map.placed() != null && map.placed().tileOf(DemoSectorBoard.LAGGARD).isPresent()));
            assertTrue(text(panel, "#market-notice").contains("frei erfundene"), "example data is labelled");

            // A click on the tile selects the stock for map, table and detail area alike.
            run(() -> {
                Treemap.Rect tile = map.placed().tileOf(DemoSectorBoard.LAGGARD).orElseThrow().bounds();
                map.click(tile.x() + tile.width() / 2, tile.y() + tile.height() / 2);
            });
            assertEquals(DemoSectorBoard.LAGGARD, onFx(() -> fixture.focus().state().symbol()));
            assertEquals(DemoSectorBoard.LAGGARD, fixture.services().focus().state().symbol(), "the focus all research views share");
            assertEquals(Optional.of(DemoSectorBoard.LAGGARD), onFx(map::selectedOnMap));
            assertEquals(Optional.of(DemoSectorBoard.LAGGARD), onFx(map::selectedInTable));
            assertEquals("−3,5 PP", text(panel, "#market-detail-3-2"), "gap to the industry in the detail area");
            assertEquals("−4,00 %", text(panel, "#market-detail-2-1"));
            snapshot(fixture.stage(), Theme.DARK, "market-map-dark.png");

            // The table selects for the map, too.
            run(() -> {
                ((ToggleButton) panel.lookup("#map-mode-tabelle")).setSelected(true);
                TableView<HeatMap.Cell> table = table(panel, "#map-table");
                table.getSelectionModel().select(table.getItems().stream()
                        .filter(cell -> cell.key().equals(DemoSectorBoard.WITH_INDUSTRY)).findFirst().orElseThrow());
            });
            assertEquals(DemoSectorBoard.WITH_INDUSTRY, onFx(() -> fixture.focus().state().symbol()));
            assertEquals(Optional.of(DemoSectorBoard.WITH_INDUSTRY), onFx(map::selectedOnMap));
            assertEquals(onFx(map::selectedOnMap), onFx(map::selectedInTable));
            assertEquals("+0,5 PP", text(panel, "#market-detail-3-2"));
            snapshot(fixture.stage(), Theme.DARK, "market-map-table-dark.png");

            // A missing return reads "k. A.", is flagged as missing and is not the zero colour.
            HeatMap.Cell missing = onFx(() -> map.map().stock(DemoSectorBoard.MISSING_RETURN).orElseThrow());
            assertTrue(missing.missingReturn());
            String hover = onFx(() -> map.hoverText(missing));
            assertTrue(hover.contains("k. A.") && hover.contains("fehlt, nicht 0 %"), hover);
            assertFalse(hover.contains("0,00 %"), hover);
            assertTrue(text(panel, "#map-unplaced").contains(DemoSectorBoard.MISSING_CAP), "stocks without capitalisation are listed apart");
            assertTrue(text(panel, "#map-coverage").contains("Werten auf der Karte"));

            // Both share classes of one company lead to the same tile.
            assertEquals(onFx(() -> map.placed().tileOf("DSW1").orElseThrow()), onFx(() -> map.placed().tileOf(DemoSectorBoard.SECOND_CLASS).orElseThrow()));
        } finally {
            close(fixture);
        }
    }

    @Test void switchingKeepsUniversePeriodSelectionAndZoom(@TempDir Path home) throws Exception {
        Fixture fixture = open(home, null, 1180, 860);
        BoardPanel sectors = fixture.sectors();
        HeatMapView map = fixture.map().map();
        try {
            showExample(fixture, sectors);
            // Sector comparison: pick the industry, all members are listed, the largest lag leads.
            run(() -> fixture.focus().group(GroupLevel.INDUSTRY, "Halbleiter"));
            TableView<SectorComparison.MemberRow> members = table(sectors, "#sector-members");
            await(() -> fx(() -> members.getItems().size() == 6));
            assertEquals(DemoSectorBoard.LAGGARD, onFx(() -> members.getItems().getFirst().stock().symbol()), "largest lag first");
            assertTrue(text(sectors, "#sector-members-caption").contains("Fallend 3 von 6 (50 %)"));
            run(() -> members.getSelectionModel().select(0));
            snapshot(fixture.stage(), Theme.DARK, "market-sectors-compare-dark.png");
            run(() -> ((ToggleButton) sectors.lookup("#market-period-week")).setSelected(true));
            assertTrue(text(sectors, "#sector-members-caption").contains("Fallend 4 von 6"), "the group numbers follow the period");
            snapshot(fixture.stage(), Theme.METAL, "market-sectors-compare-metal.png");

            // To the map: same stock, same period; zoom into its industry via the caption.
            run(() -> fixture.show(fixture.map()));
            await(() -> fx(() -> map.placed().boxes().stream().anyMatch(box -> box.cell().key().equals("Halbleiter") && box.caption().area() > 0)));
            assertEquals(Optional.of(DemoSectorBoard.LAGGARD), onFx(map::selectedOnMap));
            assertEquals(ReturnPeriod.WEEK, onFx(() -> map.map().period()));
            assertTrue(onFx(() -> ((ToggleButton) fixture.map().lookup("#market-period-week")).isSelected()));
            run(() -> {
                Treemap.Rect caption = map.placed().boxes().stream().filter(box -> box.cell().key().equals("Halbleiter")).findFirst()
                        .orElseThrow().caption();
                map.click(caption.x() + 2, caption.y() + 2);
            });
            assertEquals(new HeatMapLayout.Zoom("Technologie", "Halbleiter"), onFx(map::zoom));
            assertEquals(6, onFx(() -> map.placed().tiles().size()));
            run(() -> {
                Treemap.Rect tile = map.placed().tileOf("DHL2").orElseThrow().bounds();
                map.click(tile.x() + 3, tile.y() + 3);
            });
            snapshot(fixture.stage(), Theme.DARK, "market-map-zoom-dark.png");

            // Away to the index tab and the sectors and back: nothing is lost.
            run(() -> {
                fixture.tabs().getSelectionModel().select(0);
                fixture.show(sectors);
            });
            assertEquals("DHL2", onFx(() -> members.getSelectionModel().getSelectedItem().stock().symbol()));
            run(() -> fixture.show(fixture.map()));
            assertEquals(new HeatMapLayout.Zoom("Technologie", "Halbleiter"), onFx(map::zoom), "the map keeps its section");
            assertEquals("DHL2", onFx(() -> fixture.focus().state().symbol()));
            assertEquals(ReturnPeriod.WEEK, onFx(() -> fixture.focus().state().period()));
            assertEquals(DemoSectorBoard.UNIVERSE, onFx(() -> fixture.focus().state().universe()));

            // Back steps out level by level.
            run(() -> ((javafx.scene.control.Button) fixture.map().lookup("#map-back")).fire());
            assertEquals(new HeatMapLayout.Zoom("Technologie", null), onFx(map::zoom));
        } finally {
            close(fixture);
        }
    }

    // ------------------------------------------------------------------------------------ T14

    @Test void t14_aFailingSourceIsExplainedAndLeavesTheRestUsable(@TempDir Path home) throws Exception {
        SectorBoardPort live = new SectorBoardPort() {
            @Override public String name() {
                return "Testquelle";
            }

            @Override public List<MarketUniverse> universes() {
                return List.of(MarketUniverse.SP500);
            }

            @Override public SectorBoard load(MarketUniverse universe) {
                throw new IllegalStateException("Zugriff abgelehnt (HTTP 403).");
            }
        };
        Fixture fixture = open(home, live, 640, 600);
        BoardPanel sectors = fixture.sectors();
        try {
            // The source fails: an explanation with the way on, no exception, no broken window.
            run(() -> fixture.show(sectors));
            await(() -> fx(() -> ((Label) sectors.lookup("#market-empty-text")).getText().contains("HTTP 403")));
            assertTrue(onFx(() -> sectors.lookup("#market-empty").isVisible()));
            assertEquals(SectorBoards.State.UNAVAILABLE,
                    fixture.services().find(SectorBoards.class).orElseThrow().view(MarketUniverse.SP500).state());
            snapshot(fixture.stage(), Theme.DARK, "market-source-unavailable-dark.png");

            // The index tab next to it is untouched, and the other views still work.
            run(() -> fixture.tabs().getSelectionModel().select(0));
            assertTrue(onFx(() -> fixture.tabs().lookup("#index-browser-stub").isVisible()));
            showExample(fixture, fixture.map());
            await(() -> fx(() -> !fixture.map().map().map().isEmpty()));
            assertFalse(onFx(() -> fixture.map().lookup("#market-empty").isVisible()));
        } finally {
            close(fixture);
        }
    }

    @Test void anAutomaticSourceFillsTheViewsByItselfEvenWithoutCapitalisation(@TempDir Path home) throws Exception {
        LocalDate session = LocalDate.of(2026, 12, 21);
        SectorBoardPort live = new SectorBoardPort() {
            @Override public String name() {
                return "Testquelle";
            }

            @Override public List<MarketUniverse> universes() {
                return List.of(MarketUniverse.DAX);
            }

            @Override public SectorBoard load(MarketUniverse universe) {
                List<SectorStock> stocks = new ArrayList<>();
                String[] returns = {"-2.0", "1.0", null, "0.5"};
                for (int i = 0; i < returns.length; i++) {
                    stocks.add(new SectorStock("TEST" + i, "Test " + i, null, i < 3 ? "Testmaschinen" : "Testbanken", null, null, null, null,
                            returns[i] == null ? Map.of() : Map.of(ReturnPeriod.DAY, new PeriodReturn(new BigDecimal(returns[i]), session, null, ReturnBasis.PRICE, "EUR"))));
                }
                return new SectorBoard(universe.id(), universe.label(), "Testklassifikation", name(), CLOCK.instant(), false, null, "Testindex",
                        Map.of(), List.of(), stocks);
            }
        };
        Fixture fixture = open(home, live, 900, 640);
        try {
            // Nobody chose a universe or pressed a button: the views open on the one that fills by itself.
            run(() -> fixture.show(fixture.map()));
            await(() -> fx(() -> ((Label) fixture.map().lookup("#market-board-status")).getText().contains("DAX")));
            await(() -> fx(() -> !fixture.map().map().map().isEmpty()));
            assertEquals(MarketUniverse.DAX, onFx(() -> fixture.focus().state().universe()));
            assertFalse(onFx(() -> fixture.map().lookup("#market-empty").isVisible()));
            assertTrue(onFx(() -> fixture.map().map().map().equalAreas()));
            assertEquals(new HeatMap.Coverage(4, 4, 3), onFx(() -> fixture.map().map().map().coverage()));
            assertTrue(text(fixture.map(), "#map-banner").contains("gleich groß"));
            snapshot(fixture.stage(), Theme.DARK, "market-map-equal-areas-dark.png");
            // The last board is kept for the next start.
            assertTrue(Files.isRegularFile(home.resolve("research").resolve("sectors").resolve("sector-boards.json")));
        } finally {
            close(fixture);
        }
    }

    @Test void importedTableFeedsComparisonAndMapAndTheBriefing(@TempDir Path home) throws Exception {
        Fixture fixture = open(home, null, 900, 700);
        try {
            MarketModel model = fixture.services().find(MarketModel.class).orElseThrow();
            SectorTable.Result result = SectorTable.parse("""
                    Ticker\tCompany\tSector\tIndustry\tMarket Cap\tChange
                    TESTA\tTest A\tTestsektor\tTestchips\t6B\t-4.00%
                    TESTB\tTest B\tTestsektor\tTestchips\t2B\t0.50%
                    """, new SectorTable.Options(MarketUniverse.SP500, GroupLevel.INDUSTRY, LocalDate.of(2026, 12, 21), null, "USD"),
                    CLOCK.instant());
            model.desk().importBoard(result.board());
            assertTrue(TableImportDialog.summary(result).startsWith("2 Aktien gelesen"));
            HeatMapView map = fixture.map().map();
            run(() -> {
                fixture.show(fixture.map());
                model.load();
            });
            await(() -> fx(() -> map.map().stock("TESTA").isPresent()));
            assertTrue(text(fixture.map(), "#market-board-status").contains("Tabellenimport"));
            assertTrue(onFx(() -> fixture.map().lookup("#market-import-clear").isVisible()));
            assertFalse(onFx(() -> fixture.map().lookup("#market-notice").isVisible()), "imported data is not labelled as example data");

            // The section of the stock briefing finds the instrument by its ticker and shows its sector environment.
            ResearchViews.SectionEntry entry = fixture.views().sections().getFirst();
            assertEquals("Branchenumfeld", entry.title());
            assertEquals(300, entry.order());
            ResearchViews.Section section = onFx(() -> entry.builder().create(null, null));
            Instrument instrument = new Instrument("id-1", "Test A Inc.", "", "USD", "", "", null, List.of(), "TESTA", "Aktie", "");
            run(() -> section.show(new Selection(instrument, null)));
            // The detail area is a scroll pane that has no skin outside a scene, so its content is asked directly.
            assertEquals("TESTA · Test A", text(onFx(() -> ((javafx.scene.control.ScrollPane) section.node().lookup("#market-detail")).getContent()),
                    "#market-detail-title"));
            Instrument unknown = new Instrument("id-2", "Nicht Dabei AG", "", "EUR", "", "", null, List.of(), "", "Aktie", "");
            run(() -> section.show(new Selection(unknown, null)));
            assertTrue(text(section.node(), "#briefing-sectors-hint").contains("nicht eindeutig zu finden"));
            run(section::close);
        } finally {
            close(fixture);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(Node root, String id) {
        return (TableView<T>) root.lookup(id);
    }

    private static void snapshot(Stage stage, Theme theme, String name) throws Exception {
        Thread.sleep(250);
        onFx(() -> {
            theme.apply(stage.getScene());
            Node root = stage.getScene().getRoot();
            root.applyCss();
            ((javafx.scene.Parent) root).layout();
            UiPreview.write(root, name);
            return null;
        });
    }

    private static void await(BooleanSupplier condition) throws Exception {
        long deadline = System.currentTimeMillis() + 30_000;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) return;
            Thread.sleep(50);
        }
        fail("condition not met in time");
    }

    private static boolean fx(Callable<Boolean> check) {
        try {
            return onFx(check);
        } catch (Exception failure) {
            return false;
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
