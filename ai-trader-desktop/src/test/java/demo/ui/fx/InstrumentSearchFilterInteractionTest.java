package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.search.InstrumentSearchFilter;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

/** Navigates the instrument search window with synthetic hits: filters, empty states, stale requests. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InstrumentSearchFilterInteractionTest {
    private static final Instrument SHARE = instrument("SYN1", "Synthetik Werke AG", "SYN001", "Aktie", "ETR", "FRA");
    private static final Instrument FUND = instrument("SYN2", "Synthetik Welt Fonds", "SYN002", "Fonds", "ETR");
    private static final Instrument WARRANT = instrument("SYN3", "Call Synthetik", "SYN003", "Optionsschein", "STG");
    private static final Instrument UNTYPED = instrument("SYN4", "Synthetik Rest", "SYN004", "", "FRA");

    @Test void filtersHitsLocallyAndKeepsNewerResultsOverLateOnes() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        CountDownLatch slowStarted = new CountDownLatch(1);
        CountDownLatch releaseSlow = new CountDownLatch(1);
        CountDownLatch lateAnswered = new CountDownLatch(1);
        AtomicInteger providerCalls = new AtomicInteger();
        InstrumentSearchPort port = new InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return find(query).instruments(); }
            @Override public InstrumentSearchResult find(String query) {
                providerCalls.incrementAndGet();
                if (query.equals("langsam")) {
                    slowStarted.countDown();
                    // Ignore cancellation like a blocking network call, then answer late.
                    boolean interrupted = false;
                    while (releaseSlow.getCount() > 0) {
                        try {
                            releaseSlow.await(10, TimeUnit.SECONDS);
                        } catch (InterruptedException cancelled) {
                            interrupted = true;
                        }
                    }
                    lateAnswered.countDown();
                    if (interrupted) Thread.currentThread().interrupt();
                    return InstrumentSearchResult.of(List.of(UNTYPED));
                }
                if (query.equals("leer")) return InstrumentSearchResult.of(List.of());
                return new InstrumentSearchResult(List.of(SHARE, FUND, WARRANT, UNTYPED), 5, List.of("SYN9"), 0);
            }
        };
        MarketOverview overview = new MarketOverview(port, instrument -> List.of(), List::of);
        AtomicReference<Instrument> charted = new AtomicReference<>();
        InstrumentSearchView[] view = new InstrumentSearchView[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                view[0] = new InstrumentSearchView(overview, "", new InstrumentSearchView.Actions(
                        charted::set, instrument -> { }, instrument -> { }));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(new VBox(new HBox(view[0].toolbarActions().toArray(new Node[0])),
                        view[0]), 1000, 500));
                stage[0].show();
                return null;
            });
            // Filters stay closed until asked for; direct input searches right away.
            assertFalse(onFx(() -> lookup(stage[0], "#search-filter-bar").isVisible()));
            onFx(() -> { view[0].search("synthetik"); return null; });
            awaitTrue(() -> table(stage[0]).getItems().size() == 4);
            assertEquals("4 Treffer", onFx(() -> status(stage[0])));
            String missing = onFx(() -> ((Label) lookup(stage[0], "#search-status")).getTooltip().getText());
            assertTrue(missing.startsWith("Ein weiterer Treffer fehlt") && missing.endsWith("SYN9"), missing);
            assertEquals(SHARE, onFx(() -> table(stage[0]).getSelectionModel().getSelectedItem()));

            onFx(() -> { ((ToggleButton) lookup(stage[0], "#search-filter-toggle")).fire(); return null; });
            assertTrue(onFx(() -> lookup(stage[0], "#search-filter-bar").isVisible()));
            assertEquals(List.of("", "Aktie", "Fonds", "Optionsschein"), onFx(() -> List.copyOf(combo(stage[0], "type").getItems())));
            assertEquals(List.of("", "ETR", "FRA", "STG"), onFx(() -> List.copyOf(combo(stage[0], "exchange").getItems())));

            // Type filter narrows locally without a new provider search.
            onFx(() -> { combo(stage[0], "type").setValue("Aktie"); return null; });
            assertEquals(List.of(SHARE), onFx(() -> List.copyOf(table(stage[0]).getItems())));
            assertEquals(1, providerCalls.get());
            preview(stage[0], "metal");
            preview(stage[0], "dark");
            assertEquals("1 von 4 Treffern", onFx(() -> status(stage[0])));

            // Type Aktie on STG has no hit: an explicit empty state with a reset link.
            onFx(() -> { combo(stage[0], "exchange").setValue("STG"); return null; });
            assertTrue(onFx(() -> table(stage[0]).getItems().isEmpty()));
            String empty = onFx(() -> ((Label) lookup(stage[0], "#search-placeholder")).getText());
            assertTrue(empty.contains("Keiner der 4 geladenen Treffer"), empty);
            assertTrue(onFx(() -> lookup(stage[0], "#search-placeholder-reset").isVisible()));
            onFx(() -> { ((Hyperlink) lookup(stage[0], "#search-placeholder-reset")).fire(); return null; });
            assertEquals(4, onFx(() -> table(stage[0]).getItems().size()));
            assertEquals(InstrumentSearchFilter.NONE, view[0].filter());
            assertEquals("", onFx(() -> combo(stage[0], "type").getValue()));

            // Field restriction plus exchange: WKN search, Enter opens the chart of the remaining hit.
            onFx(() -> { combo(stage[0], "field").setValue(InstrumentSearchFilter.Field.WKN); return null; });
            onFx(() -> { view[0].search("SYN003"); return null; });
            awaitTrue(() -> table(stage[0]).getItems().size() == 1);
            onFx(() -> { combo(stage[0], "exchange").setValue("STG"); return null; });
            assertEquals(List.of(WARRANT), onFx(() -> List.copyOf(table(stage[0]).getItems())));
            onFx(() -> {
                table(stage[0]).fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                return null;
            });
            assertEquals(WARRANT, charted.get());
            // A chosen exchange stays selectable even when a new search does not offer it.
            onFx(() -> { view[0].search("leer"); return null; });
            awaitTrue(() -> ((Label) lookup(stage[0], "#search-placeholder")).getText().contains("Keine Treffer"));
            assertTrue(onFx(() -> combo(stage[0], "exchange").getItems().contains("STG")));
            onFx(() -> { view[0].setFilter(InstrumentSearchFilter.NONE); return null; });

            // A late answer to an overtaken request must not replace the newer hits.
            onFx(() -> { view[0].search("langsam"); return null; });
            assertTrue(slowStarted.await(5, TimeUnit.SECONDS));
            onFx(() -> { view[0].search("synthetik"); return null; });
            awaitTrue(() -> table(stage[0]).getItems().size() == 4);
            releaseSlow.countDown();
            assertTrue(lateAnswered.await(5, TimeUnit.SECONDS));
            Thread.sleep(300);
            onFx(() -> null);
            assertEquals(List.of(SHARE, FUND, WARRANT, UNTYPED), onFx(() -> List.copyOf(table(stage[0]).getItems())));
            assertEquals("4 Treffer", onFx(() -> status(stage[0])));
        } finally {
            releaseSlow.countDown();
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
        }
    }

    /** Snapshot the open filter bar in one theme for visual review (build/ui-preview). */
    private static void preview(Stage stage, String theme) throws Exception {
        onFx(() -> {
            stage.getScene().getStylesheets().setAll(
                    Theme.class.getResource("aitrader.css").toExternalForm(),
                    Theme.class.getResource("theme-" + theme + ".css").toExternalForm());
            stage.getScene().getRoot().applyCss();
            stage.getScene().getRoot().layout();
            UiPreview.write(stage.getScene().getRoot(), "search-filter-" + theme + ".png");
            return null;
        });
    }

    private static Node lookup(Stage stage, String id) {
        Node node = stage.getScene().lookup(id);
        assertNotNull(node, id);
        return node;
    }

    @SuppressWarnings("unchecked")
    private static <T> ComboBox<T> combo(Stage stage, String name) {
        return (ComboBox<T>) lookup(stage, "#search-filter-" + name);
    }

    @SuppressWarnings("unchecked")
    private static TableView<Instrument> table(Stage stage) {
        return (TableView<Instrument>) lookup(stage, "#search-results");
    }

    private static String status(Stage stage) {
        return ((Label) lookup(stage, "#search-status")).getText();
    }

    private static Instrument instrument(String id, String name, String wkn, String type, String... exchanges) {
        return new Instrument(id, name, String.join(", ", exchanges), "EUR", "", wkn, BigDecimal.ONE,
                List.of(exchanges), "", type);
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
