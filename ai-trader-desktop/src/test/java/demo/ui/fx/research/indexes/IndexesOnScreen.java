package demo.ui.fx.research.indexes;

import com.aresstack.aitrader.domain.MarketScope.Place;
import demo.ui.fx.Theme;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The indexes of the market overview on screen, on the invented markets of the demo mode: what the tests of both its lists need. */
abstract class IndexesOnScreen {
    private final List<IndexesView> open = new ArrayList<>();
    DemoMarkets demo;
    FxWorkspace workspace;
    Stage stage;

    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @AfterAll static void stopFx() {
        Platform.exit();
    }

    @AfterEach void tidy() throws Exception {
        for (IndexesView view : open) fx(() -> {
            view.close();
            return null;
        });
        if (stage != null) fx(() -> {
            stage.hide();
            return null;
        });
        if (demo != null) demo.close();
    }

    static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (!fx(condition)) {
            assertTrue(System.nanoTime() < until, "waited in vain for " + what);
            Thread.sleep(25);
        }
    }

    /** A window with every index and its price on screen; nobody has clicked anything. */
    IndexesView view(Path folder, double width) throws Exception {
        demo = DemoMarkets.open(DemoMarkets.EVENING);
        demo.services.provide(IndexDesk.class, IndexDesk.create(demo.context, demo.services, demo.clock));
        workspace = fx(() -> demo.workspace(folder.resolve("desk.json")));
        return window("window", width);
    }

    IndexesView window(String panelId, double width) throws Exception {
        IndexesView view = fx(() -> {
            IndexesView created = new IndexesView(demo.context, workspace, panelId);
            Scene scene = new Scene(created, width, 900);
            Theme.METAL.apply(scene);
            if (stage == null) stage = new Stage();
            stage.setScene(scene);
            stage.show();
            stage.setWidth(width);
            stage.setHeight(900);
            return created;
        });
        open.add(view);
        await("a filled list", () -> List.of(view.table(), view.branches(), view.companies()).stream().anyMatch(list -> !list.getItems().isEmpty()));
        return view;
    }

    static void press(Node node, KeyCode key) {
        node.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", key, false, false, false, false));
    }

    static void type(IndexesView view, String text) {
        ((TextField) view.lookup("#market-search .text-field")).setText(text);
    }

    /** Another window narrows the linked ones to a place, and the frame of this one passes it on. */
    void elsewhere(IndexesView view, Place place) throws Exception {
        fx(() -> workspace.showPlace(place));
        await("the place in the workspace", () -> place.equals(workspace.scope().place()));
        passOn(view);
    }

    /** The frame of a window tells it what the linked ones are narrowed to. */
    void passOn(IndexesView view) throws Exception {
        fx(() -> {
            view.show(workspace.scope());
            return null;
        });
    }
}
