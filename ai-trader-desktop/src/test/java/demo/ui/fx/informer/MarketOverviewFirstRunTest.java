package demo.ui.fx.informer;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.port.IndexCatalogPort;
import com.aresstack.aitrader.application.port.IndexMembersPort;
import com.aresstack.aitrader.domain.IndexCatalog;
import com.aresstack.aitrader.domain.IndexComposition;
import com.aresstack.aitrader.domain.MarketIndex;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.TreeTableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/**
 * First start without any stored index data: opening the market overview is all the user does.
 * The ports replay the real Comdirect collection bundled with the application (catalog over its
 * 30 real filters, members per index), with the collector's pacing shortened; no fixture data.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MarketOverviewFirstRunTest {
    private static final IndexSeed.Seed REAL = IndexSeed.read().orElseThrow();
    private static final Map<String, IndexComposition> MEMBERS = REAL.compositions().stream()
            .collect(Collectors.toMap(IndexComposition::indexIsin, Function.identity()));

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    @Test void freshInstallationLoadsByItselfAndFiltersCombine(@TempDir Path home) throws Exception {
        List<String> memberCalls = new CopyOnWriteArrayList<>();
        List<String> filters = REAL.catalog().indexes().stream().flatMap(index -> index.filters().stream())
                .map(MarketIndex.IndexFilter::label).distinct().toList();
        IndexCatalogPort catalog = progress -> {
            for (int i = 0; i < filters.size(); i++) {
                pause(60);
                progress.report(i + 1, filters.size(), filters.get(i), (i + 1) * 128 / filters.size());
            }
            return new IndexCatalog(Instant.now(), "Comdirect", REAL.catalog().sourceUrl(), REAL.catalog().indexes());
        };
        IndexMembersPort members = new IndexMembersPort() {
            @Override public IndexComposition collectMembers(MarketIndex index) {
                memberCalls.add(index.isin());
                pause(150);
                IndexComposition real = MEMBERS.get(index.isin());
                return new IndexComposition(real.indexIsin(), real.indexName(), Instant.now(), real.status(), real.expectedCount(),
                        real.members(), real.source(), real.error());
            }

            @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) {
                throw new IllegalStateException("no previous snapshot in a fresh installation");
            }
        };
        ExecutorService worker = Executors.newCachedThreadPool();
        IndexDirectory directory = new IndexDirectory(catalog, members, new JsonIndexDataStore(home.resolve("informer")));
        DesktopContext context = new DesktopContext(null, null, null, null, null, null, ListingPreference.first(), worker, directory);
        Stage[] stage = new Stage[1];
        IndexBrowserView[] view = new IndexBrowserView[1];
        try {
            onFx(() -> {
                view[0] = new IndexBrowserView(context, null);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 560, 760));
                Theme.DARK.apply(stage[0].getScene());
                stage[0].show();
                return null;
            });
            // Nothing to click: the first load starts on opening and shows its progress.
            await(() -> fx(() -> label(view[0], "#market-first-load-text").getText().contains("Schritt")));
            String progress = onFx(() -> label(view[0], "#market-first-load-text").getText());
            assertTrue(progress.contains("erstmals von Comdirect"), progress);
            snapshot(stage[0], Theme.DARK, "market-first-load-dark.png");

            await(() -> fx(() -> table(view[0], "#index-catalog").getItems().size() == 128));
            assertFalse(fx(() -> view[0].lookup(".market-first-load").isVisible()), "the list replaces the progress");

            // The searches that found nothing before.
            type(view[0], "DAX");
            List<String> dax = onFx(() -> names(view[0]));
            assertTrue(dax.contains("DAX Performance-Index"), dax.toString());
            type(view[0], "Deutschland");
            List<String> germany = onFx(() -> names(view[0]));
            assertTrue(germany.containsAll(List.of("DAX Performance-Index", "TecDAX", "MDAX Performance-Index")), germany.toString());
            type(view[0], "");

            // Selecting an index fetches its members without asking.
            onFx(() -> {
                TableView<MarketMap.IndexEntry> table = table(view[0], "#index-catalog");
                table.getItems().stream().filter(entry -> entry.index().isin().equals("DE0008469008")).findFirst()
                        .ifPresent(entry -> table.getSelectionModel().select(entry));
                return null;
            });
            await(() -> fx(() -> table(view[0], "#index-members").getItems().size() == 40));
            assertTrue(memberCalls.contains("DE0008469008"));
            assertEquals("DAX Performance-Index · 40 Werte", onFx(() -> label(view[0], "#index-members-caption").getText()));
            snapshot(stage[0], Theme.DARK, "market-indexes-dark.png");
            snapshot(stage[0], Theme.METAL, "market-indexes-metal.png");

            // An index Comdirect names no members for: said in a sentence, and its chart is still there to open.
            onFx(() -> {
                TableView<MarketMap.IndexEntry> table = table(view[0], "#index-catalog");
                table.getItems().stream().filter(entry -> entry.index().name().startsWith("MSCI World")).findFirst()
                        .ifPresent(entry -> table.getSelectionModel().select(entry));
                return null;
            });
            await(() -> fx(() -> view[0].lookup("#index-members .empty-sentence") instanceof Label sentence
                    && sentence.getText().equals("Comdirect nennt die Werte dieses Index nicht.")));
            assertEquals("Chart öffnen", onFx(() -> ((Button) view[0].lookup("#index-members .empty-action")).getText()));
            snapshot(stage[0], Theme.METAL, "market-index-without-list-metal.png");

            // Region and sector combine; the companies view fetches the members it needs by itself.
            choose(view[0], "#market-region", "Europa");
            choose(view[0], "#market-sector", "Chemie");
            // Sector indexes carry no region; choosing a region fetches their members to place them.
            await(() -> fx(() -> names(view[0]).contains("DAXsector Chemicals Performance-I..")));
            mode(view[0], "sectors");
            assertEquals(1, onFx(() -> ((TreeTableView<?>) view[0].lookup("#sector-tree")).getRoot().getChildren().size()));
            mode(view[0], "companies");
            await(() -> fx(() -> table(view[0], "#market-companies").getItems().stream()
                    .anyMatch(item -> ((MarketMap.Company) item).isin().equals("DE000BASF111"))));
            snapshot(stage[0], Theme.DARK, "market-companies-dark.png");
            snapshot(stage[0], Theme.METAL, "market-companies-metal.png");

            choose(view[0], "#market-sector", "");
            mode(view[0], "regions");
            snapshot(stage[0], Theme.DARK, "market-regions-dark.png");
            choose(view[0], "#market-region", "");
            mode(view[0], "sectors");
            snapshot(stage[0], Theme.METAL, "market-sectors-metal.png");

            // Narrow side bar slot.
            onFx(() -> {
                stage[0].setWidth(300);
                return null;
            });
            mode(view[0], "indexes");
            snapshot(stage[0], Theme.DARK, "market-narrow-dark.png");

            // All lists are read by now or known: every row tells a number or nothing, never how the reading went.
            for (String cell : onFx(() -> cells(view[0]))) {
                assertTrue(cell.matches("–|\\d+|\\d+ von \\d+"), cell);
            }
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            // Stop queued background collections before the temporary data directory goes away.
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(20, TimeUnit.SECONDS));
        }
    }

    @Test void unreachableComdirectIsExplainedWithRetry(@TempDir Path home) throws Exception {
        IndexCatalogPort catalog = progress -> {
            throw new IllegalStateException("page.goto: net::ERR_NAME_NOT_RESOLVED at https://www.comdirect.de/inf/maerkte/indizes.html");
        };
        IndexMembersPort members = new IndexMembersPort() {
            @Override public IndexComposition collectMembers(MarketIndex index) { throw new IllegalStateException("unused"); }
            @Override public IndexComposition.Change compare(IndexComposition from, IndexComposition to) { throw new IllegalStateException("unused"); }
        };
        ExecutorService worker = Executors.newCachedThreadPool();
        IndexDirectory directory = new IndexDirectory(catalog, members, new JsonIndexDataStore(home.resolve("informer")));
        DesktopContext context = new DesktopContext(null, null, null, null, null, null, ListingPreference.first(), worker, directory);
        Stage[] stage = new Stage[1];
        IndexBrowserView[] view = new IndexBrowserView[1];
        try {
            onFx(() -> {
                view[0] = new IndexBrowserView(context, null);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 420, 500));
                Theme.METAL.apply(stage[0].getScene());
                stage[0].show();
                return null;
            });
            await(() -> fx(() -> view[0].lookup("#market-retry").isVisible()));
            String text = onFx(() -> label(view[0], "#market-first-load-text").getText());
            assertTrue(text.contains("Comdirect ist gerade nicht erreichbar"), text);
            assertFalse(text.contains("net::"), "no technical text");
            snapshot(stage[0], Theme.METAL, "market-unreachable-metal.png");
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            // Stop queued background collections before the temporary data directory goes away.
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(20, TimeUnit.SECONDS));
        }
    }

    private static List<String> names(IndexBrowserView view) {
        TableView<MarketMap.IndexEntry> table = table(view, "#index-catalog");
        return table.getItems().stream().map(entry -> entry.index().name()).toList();
    }

    /** What the column "Werte" says about every index. */
    private static List<String> cells(IndexBrowserView view) {
        TableView<MarketMap.IndexEntry> table = table(view, "#index-catalog");
        var count = table.getColumns().stream().filter(column -> column.getText().equals("Werte")).findFirst().orElseThrow();
        return java.util.stream.IntStream.range(0, table.getItems().size()).mapToObj(row -> String.valueOf(count.getCellData(row))).toList();
    }

    private static void type(IndexBrowserView view, String text) throws Exception {
        onFx(() -> {
            TextField field = (TextField) view.lookup("#market-search").lookup(".text-field");
            field.setText(text);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static void choose(IndexBrowserView view, String id, String value) throws Exception {
        onFx(() -> {
            ((CompactComboBox<String>) view.lookup(id)).setValue(value);
            return null;
        });
    }

    private static void mode(IndexBrowserView view, String mode) throws Exception {
        onFx(() -> {
            ((ToggleButton) view.lookup("#market-mode-" + mode)).setSelected(true);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static <T> TableView<T> table(IndexBrowserView view, String id) {
        return (TableView<T>) view.lookup(id);
    }

    private static Label label(IndexBrowserView view, String id) {
        return (Label) view.lookup(id);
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

    private static void pause(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("collection stopped", interrupted);
        }
    }
}
