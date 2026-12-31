package demo.ui.fx.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.analysis.research.screener.ConditionText;
import com.aresstack.aitrader.analysis.research.screener.MarketFacts;
import com.aresstack.aitrader.analysis.research.screener.Measure;
import com.aresstack.aitrader.analysis.research.screener.ReadySearches;
import com.aresstack.aitrader.analysis.research.screener.SearchResult;
import com.aresstack.aitrader.analysis.research.screener.StockSearch;
import com.aresstack.aitrader.analysis.research.screener.UsualConditions;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.research.screener.SearchView.Mode;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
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
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window of the searches as somebody uses it, on the invented markets of the demo mode. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SearchViewTest {
    private final List<AutoCloseable> open = new ArrayList<>();
    private Stage stage;

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    @AfterEach void tidy() throws Exception {
        for (AutoCloseable one : open.reversed()) {
            if (one instanceof SearchView view) fx(() -> {
                view.close();
                return null;
            });
            else one.close();
        }
        if (stage != null) fx(() -> {
            stage.hide();
            return null;
        });
        PatternRules.use(PatternSettings.defaults());
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < until, "waited in vain for " + what);
            Thread.sleep(25);
        }
    }

    private DemoMarkets demo(Path folder, ConnectionController connection) {
        DemoMarkets demo = new DemoMarkets(DemoMarkets.EVENING, folder, connection);
        open.add(demo);
        return demo;
    }

    private SearchView view(DemoMarkets demo, double width, double height) throws Exception {
        return view(demo, null, "window", width, height);
    }

    private SearchView view(DemoMarkets demo, FxWorkspace workspace, String panelId, double width, double height) throws Exception {
        ViewMemory memory = demo.services.find(ViewMemory.class).orElseThrow();
        SearchView view = fx(() -> {
            SearchView created = new SearchView(demo.context, workspace, demo.searches(), memory, panelId);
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
        return view;
    }

    private static List<String> names(SearchView view) {
        return view.table().rows().stream().map(row -> row.stock().name()).toList();
    }

    private static List<String> texts(Node node) {
        List<String> texts = new ArrayList<>();
        if (!node.isVisible()) return texts;
        if (node instanceof Label label && label.getText() != null && !label.getText().isBlank()) texts.add(label.getText());
        if (node instanceof Parent parent) parent.getChildrenUnmodifiable().forEach(child -> texts.addAll(texts(child)));
        return texts;
    }

    private static MenuItem item(List<MenuItem> items, String text) {
        return items.stream().filter(item -> text.equals(item.getText())).findFirst().orElseThrow(() -> new AssertionError(text + " in " + items.stream().map(MenuItem::getText).toList()));
    }

    @Test void itOpensWithHitsAReasonAndTheChartOfTheFirstOne(@TempDir Path folder) throws Exception {
        DemoMarkets demo = demo(folder, null);
        SearchView view = view(demo, 1150, 640);
        long started = System.nanoTime();
        await("the first hits", () -> !view.table().rows().isEmpty() && view.detail().shown() != null);
        assertTrue(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - started) < 8);
        fx(() -> {
            assertEquals(DemoMarkets.US, view.market(), "without a security in focus the largest market");
            assertEquals(Mode.WIDE, view.mode());
            assertEquals(ReadySearches.PULLBACK, view.asked(), "what the user looks for most");
            HitTable.Row first = view.table().rows().getFirst();
            assertEquals(first.stock(), view.detail().shown());
            assertFalse(first.hit().reason().isBlank());
            assertTrue(view.detail().chart().chart().candles().size() > 200);
            assertEquals(4, view.detail().asked().size(), "one line for every condition");
            assertTrue(view.detail().asked().stream().allMatch(line -> line.startsWith("✓")), view.detail().asked().toString());
            return null;
        });

        // Another search: a click in the list is enough, and the numbers stand beside the names.
        await("all searches", () -> demo.searches().result(DemoMarkets.US, ReadySearches.PATTERN.id()).isPresent());
        fx(() -> {
            view.list().getSelectionModel().select(ReadySearches.FALLEN);
            return null;
        });
        SearchResult fallen = demo.searches().result(DemoMarkets.US, ReadySearches.FALLEN.id()).orElseThrow();
        await("the losers", () -> names(view).equals(fallen.hits().stream().map(hit -> hit.stock().name()).toList()));
        fx(() -> {
            assertTrue(view.table().rows().getFirst().value(Measure.CHANGE) <= -4);
            List<String> shown = texts(view.list());
            assertTrue(shown.contains("Stark gefallen") && shown.contains(String.valueOf(fallen.hits().size())), shown.toString());
            assertTrue(shown.contains(fallen.freshHits() + " neu"), shown.toString());
            return null;
        });

        // The next time everything is as it was left.
        SearchView again = view(demo, 1150, 640);
        await("the same search", () -> names(again).equals(names(view)));
        assertEquals(ReadySearches.FALLEN, fx(again::asked));
    }

    @Test void nothingIsSelectedInOtherWindowsUntilTheUserPicksAHit(@TempDir Path folder) throws Exception {
        DemoMarkets demo = demo(null, null);
        FxWorkspace workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        SearchView view = view(demo, workspace, "window", 1150, 640);
        await("the first hits", () -> view.table().rows().size() > 1);
        Thread.sleep(400);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "opening the window changes no other one");
        String wanted = fx(() -> {
            view.table().getSelectionModel().select(1);
            return view.table().rows().get(1).stock().isin();
        });
        await("its details beside the list", () -> wanted.equals(view.detail().shown().isin()));
        Thread.sleep(400);
        assertEquals("", fx(() -> DemoMarkets.picked(workspace)), "marking a hit changes no other window either");
        fx(() -> {
            view.table().fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("the linked windows", () -> wanted.equals(DemoMarkets.picked(workspace)));
    }

    @Test void anOwnSearchIsPutTogetherWatchedChangedAndDeleted(@TempDir Path folder) throws Exception {
        DemoMarkets demo = demo(folder, null);
        SearchView view = view(demo, 1150, 640);
        await("the market", () -> demo.desk().facts(DemoMarkets.US).filter(facts -> facts.stocks().size() == 60).isPresent() && !view.table().rows().isEmpty());
        fx(() -> {
            ((Button) view.lookup("#search-new")).fire();
            assertTrue(view.editing());
            assertFalse(view.lookup("#search-delete").isVisible(), "there is nothing to delete yet");
            view.editor().add(UsualConditions.of(Measure.PE));
            return null;
        });
        await("the hits of the draft", () -> view.asked().conditions().size() == 2 && !view.table().rows().isEmpty());
        MarketFacts facts = demo.desk().facts(DemoMarkets.US).orElseThrow();
        // A new search starts with "above the 200-day line"; the second condition is the one just added.
        long cheap = facts.stocks().stream().filter(stock -> stock.close(0) > IntStream.range(0, 200).mapToDouble(stock::close).average().orElseThrow())
                .filter(stock -> facts.value(stock, Measure.PE, 0) > 0 && facts.value(stock, Measure.PE, 0) <= 20).count();
        fx(() -> {
            assertEquals(cheap, view.table().rows().size());
            assertTrue(texts(view.editor()).contains(cheap + " Treffer"), texts(view.editor()).toString());
            TextField name = view.editor().name();
            assertEquals("", name.getText());
            assertFalse(name.getPromptText().isBlank(), "without a name it is called by what it asks");
            name.setText("Günstig");
            ((Button) view.lookup("#search-save")).fire();
            assertFalse(view.editing());
            assertEquals("Günstig", view.asked().name());
            assertTrue(((ToggleButton) view.lookup("#search-bell")).isSelected(), "a new own search tells about new hits");
            return null;
        });
        StockSearch own = demo.searches().book().own().getFirst();
        await("its result", () -> demo.searches().result(DemoMarkets.US, own.id()).isPresent() && view.table().rows().size() == cheap);

        // The bell is the alarm: off here, gone there, and the other way round.
        fx(() -> {
            ((ToggleButton) view.lookup("#search-bell")).fire();
            return null;
        });
        assertTrue(demo.alerts.all().isEmpty());
        demo.searches().ring(own.id(), DemoMarkets.US, true);
        await("the bell", () -> ((ToggleButton) view.lookup("#search-bell")).isSelected());

        // Renamed and changed in the editor; the same search, not a second one.
        fx(() -> {
            item(view.options(), "Bearbeiten und umbenennen").fire();
            view.editor().name().setText("Sehr günstig");
            ((Button) view.lookup("#search-save")).fire();
            return null;
        });
        assertEquals(List.of("Sehr günstig"), demo.searches().book().own().stream().map(StockSearch::name).toList());

        // A ready search is adapted as an own one and stays itself.
        fx(() -> {
            view.look(DemoMarkets.US, ReadySearches.OVERSOLD.id());
            item(view.options(), "Anpassen").fire();
            view.editor().add(ConditionText.read("change >= 0"));
            ((Button) view.lookup("#search-save")).fire();
            return null;
        });
        assertEquals(List.of("Sehr günstig", ReadySearches.OVERSOLD.name() + " 2"), demo.searches().book().own().stream().map(StockSearch::name).toList());

        // Deleted by mistake: one click brings it back.
        fx(() -> {
            view.look(DemoMarkets.US, own.id());
            assertNotNull(item(view.options(), "Löschen"));
            ((Button) view.lookup("#search-edit")).fire();
            ((Button) view.lookup("#search-delete")).fire();
            assertFalse(view.editing());
            return null;
        });
        await("another search", () -> ReadySearches.PULLBACK.equals(view.asked()));
        assertEquals(1, demo.searches().book().own().size());
        fx(() -> {
            assertTrue(texts(view).contains("„Sehr günstig“ ist gelöscht."), texts(view).toString());
            ((Hyperlink) view.lookup(".search-strip .hyperlink")).fire();
            return null;
        });
        await("the search again", () -> view.asked().id().equals(own.id()));
        assertTrue(demo.searches().rings(DemoMarkets.US, own.id()), "with its bell");
    }

    @Test void withoutAHitTheNearestSharesAreShown() throws Exception {
        DemoMarkets demo = demo(null, null);
        StockSearch never = demo.searches().save(new StockSearch(SearchBook.newId(), "Nie", "", ConditionText.readAll("change >= 35"), null, true), DemoMarkets.US);
        SearchView view = view(demo, 1150, 640);
        await("the market", () -> !view.table().rows().isEmpty());
        fx(() -> {
            view.look(DemoMarkets.US, never.id());
            return null;
        });
        await("the nearest", () -> texts(view).contains("Kein Treffer. Am nächsten dran:"));
        fx(() -> {
            assertFalse(view.table().rows().isEmpty());
            assertTrue(view.detail().asked().getFirst().startsWith("–"), view.detail().asked().toString());
            return null;
        });
    }

    @Test void aNarrowWindowKeepsNamePriceAndChange() throws Exception {
        DemoMarkets demo = demo(null, null);
        SearchView view = view(demo, 300, 620);
        await("the first hits", () -> !view.table().rows().isEmpty());
        fx(() -> {
            assertEquals(Mode.NARROW, view.mode());
            assertNull(view.lookup("#search-list"), "the searches are a drop-down here");
            assertNotNull(view.lookup("#search-choice"));
            assertNotNull(view.lookup("#hit-chart"), "the chart stands below the hits");
            return null;
        });
        await("the narrow columns", () -> !view.table().getColumns().stream().filter(column -> "hit-price".equals(column.getId())).findFirst().orElseThrow().isVisible());
        fx(() -> {
            view.applyCss();
            view.layout();
            String price = ConditionText.value(Measure.PRICE, view.table().rows().getFirst().stock().close(0), view.table().rows().getFirst().stock().currency());
            assertTrue(texts(view.table()).contains(price), "the price moves into the lower line: " + texts(view.table()));
            assertTrue(view.table().getColumns().stream().filter(column -> "hit-change".equals(column.getId())).findFirst().orElseThrow().isVisible());
            return null;
        });
        fx(() -> {
            stage.setHeight(340);
            return null;
        });
        await("only the hits", () -> view.detail().getScene() == null);
        fx(() -> {
            stage.setWidth(1200);
            stage.setHeight(700);
            return null;
        });
        await("all three", () -> view.mode() == Mode.WIDE && view.list().getScene() != null && view.detail().getScene() != null);
    }

    @Test void withoutAConnectionItSaysWhatToDo() throws Exception {
        ConnectionController connection = fx(() -> new ConnectionController(new BrokerSessionPort() {
            @Override public void connect() {
            }

            @Override public boolean isConnected() {
                return false;
            }

            @Override public void close() {
            }
        }));
        open.add(() -> fx(() -> {
            connection.close();
            return null;
        }));
        DemoMarkets demo = new DemoMarkets(DemoMarkets.EVENING, null, connection);
        open.add(demo);
        demo.online.set(false);
        demo.desk().markets().all();
        SearchView view = view(demo, 1150, 640);
        await("the way in", () -> texts(view.table()).stream().anyMatch(text -> text.contains("Nach der Anmeldung")));
        assertTrue(fx(() -> view.table().lookupAll(".button").stream().anyMatch(node -> node instanceof Button button && "Anmelden".equals(button.getText()))));
    }

    @Test void theStrictnessOfThePatternsCountsAtOnceAndTheirShapeCanBeShown() throws Exception {
        DemoMarkets demo = demo(null, null);
        SearchView view = view(demo, 1150, 640);
        await("the market", () -> !view.table().rows().isEmpty() && demo.searches().result(DemoMarkets.US, ReadySearches.PATTERN.id()).isPresent());
        fx(() -> {
            view.look(DemoMarkets.US, ReadySearches.PATTERN.id());
            return null;
        });
        PatternRules.use(PatternSettings.of(PatternStrictness.LOOSE));
        await("the patterns under the new rules", () -> demo.searches().result(DemoMarkets.US, ReadySearches.PATTERN.id()).filter(result -> !result.hits().isEmpty()).isPresent()
                && view.detail().shown() != null && !view.detail().patterns().isEmpty());
        fx(() -> {
            DetailPresentation shown = new DetailPresentation(view.detail(), "Chart des ausgewählten Treffers", view::loading);
            List<Presentable.Item> items = shown.items();
            assertEquals("chart", items.getFirst().id());
            assertTrue(items.size() > 1, items.toString());
            Presentable.Spot spot = shown.show(items.get(1).id()).orElseThrow();
            assertTrue(spot.area().get().getWidth() > 0);
            shown.release();
            assertTrue(shown.show("unknown").isEmpty());
            return null;
        });
    }
}
