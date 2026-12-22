package demo.ui.fx.research.sectors;

import com.aresstack.aitrader.adapter.demo.research.sectors.DemoSectorBoard;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMap;
import com.aresstack.aitrader.analysis.research.sectors.map.HeatMapLayout;
import com.aresstack.aitrader.analysis.research.sectors.map.Treemap;
import com.aresstack.aitrader.analysis.research.sectors.SectorComparison;
import com.aresstack.aitrader.application.research.sectors.MarketUniverse;
import com.aresstack.aitrader.application.research.sectors.ScreenerHits;
import com.aresstack.aitrader.application.research.sectors.SectorBoardPort;
import com.aresstack.aitrader.application.research.sectors.UpcomingEvents;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.research.sectors.GroupLevel;
import com.aresstack.aitrader.domain.research.sectors.ReturnPeriod;
import com.aresstack.aitrader.domain.research.sectors.SectorBoard;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.research.sectors.MarketOverviewHost.Section;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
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
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The market overview with its switch, on the synthetic example universe: acceptance T08 (map and
 * table select the same stock, missing is not zero) and T14 (a failing module leaves the rest
 * usable), plus the shared focus across the views.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MarketOverviewHostTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-22T08:00:00Z"), ZoneId.of("Europe/Berlin"));

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    private record Fixture(ExecutorService worker, Stage stage, MarketOverviewHost host) { }

    private static Fixture open(Path home, SectorBoardPort live, MarketOverviewHost.Sources sources, double width, double height) throws Exception {
        ExecutorService worker = Executors.newCachedThreadPool();
        DesktopContext context = new DesktopContext(null, null, null, null, null, null, ListingPreference.first(), worker);
        MarketDesk desk = new MarketDesk(live, new JsonSectorBoardStore(home.resolve("market").resolve("sector-imports.json")), CLOCK, worker,
                ScreenerHits::none, UpcomingEvents::none);
        MarketOverviewHost.Sources used = sources != null ? sources : new MarketOverviewHost.Sources(
                () -> Optional.of(MarketSection.of(new Label("Indexbrowser"), () -> { })), Optional::empty, Optional::empty);
        return onFx(() -> {
            MarketOverviewHost host = new MarketOverviewHost(context, null, desk, used);
            Stage stage = new Stage();
            stage.setScene(new Scene(host, width, height));
            Theme.DARK.apply(stage.getScene());
            stage.show();
            return new Fixture(worker, stage, host);
        });
    }

    private static void close(Fixture fixture) throws Exception {
        onFx(() -> {
            fixture.host().close();
            fixture.stage().close();
            return null;
        });
        fixture.worker().shutdownNow();
        assertTrue(fixture.worker().awaitTermination(20, TimeUnit.SECONDS));
    }

    private static void showExample(Fixture fixture, Section section) throws Exception {
        onFx(() -> {
            fixture.host().select(section);
            fixture.host().focus().universe(DemoSectorBoard.UNIVERSE);
            return null;
        });
        await(() -> fx(() -> fixture.host().lookup("#market-board-status") instanceof Label label
                && label.getText().contains("Demo-Universum")));
    }

    // ------------------------------------------------------------------------------------ T08

    @Test void t08_mapAndTableSelectTheSameStockAndMissingIsNotZero(@TempDir Path home) throws Exception {
        Fixture fixture = open(home, null, null, 1180, 820);
        MarketOverviewHost host = fixture.host();
        try {
            showExample(fixture, Section.MAP);
            HeatMapView map = (HeatMapView) host.view(Section.MAP);
            await(() -> fx(() -> map.placed() != null && map.placed().tileOf(DemoSectorBoard.LAGGARD).isPresent()));
            assertTrue(onFx(() -> ((Label) host.lookup("#market-notice")).getText()).contains("frei erfundene"), "example data is labelled");

            // A click on the tile selects the stock for map, table and detail area alike.
            onFx(() -> {
                Treemap.Rect tile = map.placed().tileOf(DemoSectorBoard.LAGGARD).orElseThrow().bounds();
                map.click(tile.x() + tile.width() / 2, tile.y() + tile.height() / 2);
                return null;
            });
            assertEquals(DemoSectorBoard.LAGGARD, onFx(() -> host.focus().state().symbol()));
            assertEquals(Optional.of(DemoSectorBoard.LAGGARD), onFx(map::selectedOnMap));
            assertEquals(Optional.of(DemoSectorBoard.LAGGARD), onFx(map::selectedInTable));
            assertEquals("−3,5 PP", onFx(() -> ((Label) host.lookup("#market-detail-3-2")).getText()), "gap to the industry in the detail area");
            assertEquals("−4,00 %", onFx(() -> ((Label) host.lookup("#market-detail-2-1")).getText()));
            snapshot(fixture.stage(), Theme.DARK, "market-map-dark.png");

            // The table selects for the map, too.
            onFx(() -> {
                ((ToggleButton) host.lookup("#map-mode-tabelle")).setSelected(true);
                TableView<HeatMap.Cell> table = table(host, "#map-table");
                table.getSelectionModel().select(table.getItems().stream()
                        .filter(cell -> cell.key().equals(DemoSectorBoard.WITH_INDUSTRY)).findFirst().orElseThrow());
                return null;
            });
            assertEquals(DemoSectorBoard.WITH_INDUSTRY, onFx(() -> host.focus().state().symbol()));
            assertEquals(Optional.of(DemoSectorBoard.WITH_INDUSTRY), onFx(map::selectedOnMap));
            assertEquals(onFx(map::selectedOnMap), onFx(map::selectedInTable));
            assertEquals("+0,5 PP", onFx(() -> ((Label) host.lookup("#market-detail-3-2")).getText()));
            snapshot(fixture.stage(), Theme.DARK, "market-map-table-dark.png");

            // A missing return reads "k. A.", is flagged as missing and is not the zero colour.
            HeatMap.Cell missing = onFx(() -> map.map().stock(DemoSectorBoard.MISSING_RETURN).orElseThrow());
            assertTrue(missing.missingReturn());
            String hover = onFx(() -> map.hoverText(missing));
            assertTrue(hover.contains("k. A.") && hover.contains("fehlt, nicht 0 %"), hover);
            assertFalse(hover.contains("0,00 %"), hover);
            assertTrue(onFx(() -> ((Label) host.lookup("#map-unplaced")).getText()).contains(DemoSectorBoard.MISSING_CAP),
                    "stocks without capitalisation are listed apart");
            assertTrue(onFx(() -> ((Label) host.lookup("#map-coverage")).getText()).contains("Werten auf der Karte"));

            // Both share classes of one company lead to the same tile.
            assertEquals(onFx(() -> map.placed().tileOf("DSW1").orElseThrow()), onFx(() -> map.placed().tileOf(DemoSectorBoard.SECOND_CLASS).orElseThrow()));
        } finally {
            close(fixture);
        }
    }

    @Test void switchingKeepsUniversePeriodSelectionAndZoom(@TempDir Path home) throws Exception {
        Fixture fixture = open(home, null, null, 1180, 820);
        MarketOverviewHost host = fixture.host();
        try {
            showExample(fixture, Section.SECTORS);
            // Sector comparison: pick the industry, all members are listed, the largest lag leads.
            onFx(() -> {
                host.focus().group(GroupLevel.INDUSTRY, "Halbleiter");
                return null;
            });
            TableView<SectorComparison.MemberRow> members = table(host, "#sector-members");
            await(() -> fx(() -> members.getItems().size() == 6));
            assertEquals(DemoSectorBoard.LAGGARD, onFx(() -> members.getItems().getFirst().stock().symbol()), "largest lag first");
            assertTrue(onFx(() -> ((Label) host.lookup("#sector-members-caption")).getText()).contains("Fallend"));
            onFx(() -> {
                members.getSelectionModel().select(0);
                ((ToggleButton) host.lookup("#market-period-week")).setSelected(true);
                return null;
            });
            snapshot(fixture.stage(), Theme.DARK, "market-sectors-compare-dark.png");
            snapshot(fixture.stage(), Theme.METAL, "market-sectors-compare-metal.png");

            // To the map: same stock, same period; zoom into its industry via the caption.
            onFx(() -> {
                host.select(Section.MAP);
                return null;
            });
            HeatMapView map = (HeatMapView) host.view(Section.MAP);
            assertEquals(Optional.of(DemoSectorBoard.LAGGARD), onFx(map::selectedOnMap));
            assertEquals(ReturnPeriod.WEEK, onFx(() -> map.map().period()));
            onFx(() -> {
                Treemap.Rect caption = map.placed().boxes().stream().filter(box -> box.cell().key().equals("Halbleiter")).findFirst()
                        .orElseThrow().caption();
                map.click(caption.x() + 2, caption.y() + 2);
                return null;
            });
            assertEquals(new HeatMapLayout.Zoom("Technologie", "Halbleiter"), onFx(map::zoom));
            assertEquals(6, onFx(() -> map.placed().tiles().size()));
            onFx(() -> {
                Treemap.Rect tile = map.placed().tileOf("DHL2").orElseThrow().bounds();
                map.click(tile.x() + 3, tile.y() + 3);
                return null;
            });
            snapshot(fixture.stage(), Theme.DARK, "market-map-zoom-dark.png");

            // Away to calendar and index browser and back: nothing is lost.
            onFx(() -> {
                host.select(Section.CALENDAR);
                host.select(Section.INDEXES);
                host.select(Section.MAP);
                return null;
            });
            assertEquals(new HeatMapLayout.Zoom("Technologie", "Halbleiter"), onFx(map::zoom), "the map keeps its section");
            assertEquals("DHL2", onFx(() -> host.focus().state().symbol()));
            assertEquals(ReturnPeriod.WEEK, onFx(() -> host.focus().state().period()));
            assertEquals(DemoSectorBoard.UNIVERSE, onFx(() -> host.focus().state().universe()));
            onFx(() -> {
                host.select(Section.SECTORS);
                return null;
            });
            assertEquals("DHL2", onFx(() -> members.getSelectionModel().getSelectedItem().stock().symbol()));

            // Back steps out level by level.
            onFx(() -> {
                host.select(Section.MAP);
                ((javafx.scene.control.Button) host.lookup("#map-back")).fire();
                return null;
            });
            assertEquals(new HeatMapLayout.Zoom("Technologie", null), onFx(map::zoom));
        } finally {
            close(fixture);
        }
    }

    // ------------------------------------------------------------------------------------ T14

    @Test void t14_aFailingModuleLeavesTheOtherViewsUsable(@TempDir Path home) throws Exception {
        AtomicReference<RuntimeException> failure = new AtomicReference<>(new IllegalStateException("Zugriff abgelehnt (HTTP 403)."));
        SectorBoardPort live = new SectorBoardPort() {
            @Override public String name() {
                return "Testquelle";
            }

            @Override public List<MarketUniverse> universes() {
                return List.of(MarketUniverse.SP500);
            }

            @Override public SectorBoard load(MarketUniverse universe) {
                throw failure.get();
            }
        };
        MarketOverviewHost.Sources sources = new MarketOverviewHost.Sources(
                () -> Optional.of(MarketSection.of(new Label("Indexbrowser") {{ setId("index-browser-stub"); }}, () -> { })),
                () -> {
                    throw new IllegalStateException("Kalenderquelle antwortet nicht.");
                },
                () -> {
                    throw new NoClassDefFoundError("finviz/Adapter");
                });
        Fixture fixture = open(home, live, sources, 620, 560);
        MarketOverviewHost host = fixture.host();
        try {
            // The source fails: an explanation with the way on, no exception, no broken window.
            onFx(() -> {
                host.select(Section.SECTORS);
                return null;
            });
            await(() -> fx(() -> ((Label) host.lookup("#market-empty-text")).getText().contains("HTTP 403")));
            assertTrue(onFx(() -> host.lookup("#market-empty").isVisible()));
            snapshot(fixture.stage(), Theme.DARK, "market-source-unavailable-dark.png");

            // Calendar and screener fail on creation: a hint in their place.
            onFx(() -> {
                host.select(Section.CALENDAR);
                return null;
            });
            String calendar = onFx(() -> ((Label) host.lookup("#market-section-hint-calendar")).getText());
            assertTrue(calendar.contains("Kalenderquelle antwortet nicht") && calendar.contains("funktionieren weiter"), calendar);
            onFx(() -> {
                host.select(Section.SCREENER);
                return null;
            });
            assertTrue(onFx(() -> host.lookup("#market-section-hint-screener").isVisible()));

            // The existing index browser and the other views still work.
            onFx(() -> {
                host.select(Section.INDEXES);
                return null;
            });
            assertTrue(onFx(() -> host.lookup("#index-browser-stub").isVisible()));
            assertFalse(onFx(() -> host.lookup("#market-empty").isVisible()));
            showExample(fixture, Section.MAP);
            HeatMapView map = (HeatMapView) host.view(Section.MAP);
            await(() -> fx(() -> !map.map().isEmpty()));
            assertFalse(onFx(() -> host.lookup("#market-empty").isVisible()));
        } finally {
            close(fixture);
        }
    }

    @Test void importedTableFeedsComparisonAndMap(@TempDir Path home) throws Exception {
        Fixture fixture = open(home, null, null, 900, 700);
        MarketOverviewHost host = fixture.host();
        try {
            MarketDesk desk = new MarketDesk(null, new JsonSectorBoardStore(home.resolve("market").resolve("sector-imports.json")), CLOCK,
                    fixture.worker(), ScreenerHits::none, UpcomingEvents::none);
            var result = com.aresstack.aitrader.application.research.sectors.SectorTable.parse("""
                    Ticker\tCompany\tSector\tIndustry\tMarket Cap\tChange
                    TESTA\tTest A\tTestsektor\tTestchips\t6B\t-4.00%
                    TESTB\tTest B\tTestsektor\tTestchips\t2B\t0.50%
                    """, new com.aresstack.aitrader.application.research.sectors.SectorTable.Options(MarketUniverse.SP500, GroupLevel.INDUSTRY,
                    java.time.LocalDate.of(2026, 12, 21), null, "USD"), CLOCK.instant());
            desk.importBoard(result.board());
            assertTrue(TableImportDialog.summary(result).startsWith("2 Aktien gelesen"));
            onFx(() -> {
                host.select(Section.MAP);
                return null;
            });
            HeatMapView map = (HeatMapView) host.view(Section.MAP);
            await(() -> fx(() -> map.map().stock("TESTA").isPresent()));
            assertTrue(onFx(() -> ((Label) host.lookup("#market-board-status")).getText()).contains("Tabellenimport"));
            assertTrue(onFx(() -> host.lookup("#market-import-clear").isVisible()));
            assertFalse(onFx(() -> host.lookup("#market-notice").isVisible()), "imported data is not labelled as example data");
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
