package demo.ui.fx.timeframe;

import com.aresstack.aitrader.analysis.timeframe.Timeframe;
import com.aresstack.aitrader.analysis.timeframe.TimeframePreferences;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import demo.ui.fx.MultiTimeframeView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** The legend's "+" button and the right-click menu of an entry drive the shared timeframe preferences. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MultiTimeframeLegendTest {
    @Test void plusButtonAndLineMenuChangeLadderAndColours() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        TimeframeSettings.get().update(TimeframePreferences.defaults());
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), instrument -> List.of(), null, null, List::of);
        MultiTimeframeView[] view = new MultiTimeframeView[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                view[0] = new MultiTimeframeView(overview, new ConnectionController(broker));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1000, 360));
                Theme.DARK.apply(stage[0].getScene());
                stage[0].show();
                view[0].applyCss();
                view[0].layout();
                return null;
            });
            // A switched-off timeframe leaves the legend; the "+" menu offers it again.
            onFx(() -> {
                TimeframeSettings.get().update(TimeframePreferences.defaults().withEnabled(Timeframe.FOUR_YEARS, false));
                return null;
            });
            onFx(() -> {
                view[0].applyCss();
                view[0].layout();
                List<ToggleButton> pills = view[0].lookupAll(".legend-pill").stream().filter(node -> !node.getStyleClass().contains("layer-pill")).map(node -> (ToggleButton) node).toList();
                assertEquals(9, pills.stream().filter(ToggleButton::isVisible).count(), "nine visible entries without 4J");
                UiPreview.write(view[0], "timeframes-legend-dark.png");
                Button add = (Button) view[0].lookup("#timeframe-add");
                assertNotNull(add);
                add.fire();
                return null;
            });
            Thread.sleep(300);
            onFx(() -> {
                ContextMenu menu = openMenu();
                assertNotNull(menu, "the plus menu is open");
                MenuItem fourYears = menu.getItems().stream().filter(item -> item.getText() != null && item.getText().startsWith("4J")).findFirst().orElseThrow();
                assertEquals(3, menu.getItems().size(), "4J, separator, dialog");
                fourYears.fire();
                menu.hide();
                return null;
            });
            Thread.sleep(200);
            assertTrue(onFx(() -> TimeframeSettings.get().preferences().enabled(Timeframe.FOUR_YEARS)), "plus brought 4J back");
            assertEquals(10, (int) onFx(() -> (int) view[0].lookupAll(".legend-pill").stream().filter(node -> node.isVisible() && !node.getStyleClass().contains("layer-pill")).count()));

            // Right-click menu of an entry: another colour and another timeframe for the same line.
            onFx(() -> {
                ToggleButton oneDay = pill(view[0], "1T");
                oneDay.getContextMenu().show(oneDay, 0, 0);
                return null;
            });
            Thread.sleep(300);
            onFx(() -> {
                ToggleButton oneDay = pill(view[0], "1T");
                ContextMenu menu = oneDay.getContextMenu();
                Menu colour = (Menu) menu.getItems().get(1);
                assertEquals("Farbe", colour.getText());
                colour.getItems().stream().filter(item -> "#00BCD4".equals(item.getText())).findFirst().orElseThrow().fire();
                menu.hide();
                return null;
            });
            Thread.sleep(200);
            assertEquals("#00BCD4", onFx(() -> TimeframeSettings.get().preferences().colour(Timeframe.ONE_DAY)));
            onFx(() -> {
                ToggleButton sixWeeks = pill(view[0], "6W");
                sixWeeks.getContextMenu().show(sixWeeks, 0, 0);
                return null;
            });
            Thread.sleep(300);
            onFx(() -> {
                ToggleButton sixWeeks = pill(view[0], "6W");
                ContextMenu menu = sixWeeks.getContextMenu();
                Menu span = (Menu) menu.getItems().get(0);
                assertEquals("Zeitraum", span.getText());
                assertTrue(span.getItems().stream().filter(item -> item.getText().startsWith("8J")).findFirst().orElseThrow().isDisable(),
                        "a timeframe that another entry already shows is not offered");
                // Remove 6W first, then the 'Zeitraum' choice becomes possible for what is free.
                menu.getItems().stream().filter(item -> "Aus der Leiter entfernen".equals(item.getText())).findFirst().orElseThrow().fire();
                menu.hide();
                return null;
            });
            Thread.sleep(200);
            assertFalse(onFx(() -> TimeframeSettings.get().preferences().enabled(Timeframe.SIX_WEEKS)));
            onFx(() -> {
                ToggleButton threeWeeks = pill(view[0], "3W");
                threeWeeks.getContextMenu().show(threeWeeks, 0, 0);
                return null;
            });
            Thread.sleep(300);
            onFx(() -> {
                ToggleButton threeWeeks = pill(view[0], "3W");
                Menu span = (Menu) threeWeeks.getContextMenu().getItems().get(0);
                MenuItem sixWeeks = span.getItems().stream().filter(item -> item.getText().startsWith("6W")).findFirst().orElseThrow();
                assertFalse(sixWeeks.isDisable(), "the freed timeframe can be chosen");
                sixWeeks.fire();
                threeWeeks.getContextMenu().hide();
                return null;
            });
            Thread.sleep(200);
            TimeframePreferences after = onFx(() -> TimeframeSettings.get().preferences());
            assertTrue(after.enabled(Timeframe.SIX_WEEKS), "the line now shows 6W");
            assertFalse(after.enabled(Timeframe.THREE_WEEKS), "and no longer 3W");
        } finally {
            onFx(() -> {
                if (view[0] != null) view[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            TimeframeSettings.get().update(TimeframePreferences.defaults());
        }
    }

    private static ToggleButton pill(MultiTimeframeView view, String abbreviation) {
        return view.lookupAll(".legend-pill").stream().filter(node -> !node.getStyleClass().contains("layer-pill")).map(node -> (ToggleButton) node)
                .filter(button -> button.getTooltip() != null && Timeframe.longestFirst().stream()
                        .anyMatch(timeframe -> timeframe.abbreviation().equals(abbreviation) && button.getTooltip().getText().startsWith(timeframe.label())))
                .findFirst().orElseThrow();
    }

    private static ContextMenu openMenu() {
        return javafx.stage.Window.getWindows().stream().filter(window -> window instanceof ContextMenu && window.isShowing())
                .map(window -> (ContextMenu) window).findFirst().orElse(null);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
