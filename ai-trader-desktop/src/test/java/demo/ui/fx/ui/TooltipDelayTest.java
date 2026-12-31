package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import javafx.scene.robot.Robot;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Every tooltip follows the application's wait, in windows opened before and after; a chosen wait stays. Of two the inner one speaks. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TooltipDelayTest {
    @BeforeAll static void startFx() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    /** What is shown after the mouse has moved within this node, as soon as it is what is expected. */
    static List<String> pointAt(Node node, String expected) throws Exception {
        for (int step = 0; step < 2; step++) {
            int by = 3 * step;
            onFx(() -> {
                Bounds place = node.localToScreen(node.getBoundsInLocal());
                new Robot().mouseMove(place.getCenterX() + by, place.getCenterY());
                return null;
            });
            Thread.sleep(80);
        }
        List<String> shown = List.of();
        for (int tries = 0; tries < 60 && !shown.equals(List.of(expected)); tries++) {
            Thread.sleep(50);
            shown = onFx(() -> Window.getWindows().stream().filter(window -> window instanceof Tooltip && window.isShowing()).map(window -> ((Tooltip) window).getText()).toList());
        }
        return shown;
    }

    @Test void whatLiesInARowThatExplainsItselfHasTheFirstWord() throws Exception {
        Preferences store = Preferences.userRoot().node("aitrader-test-tooltip-" + System.nanoTime());
        Label rate = new Label("54 %"), name = new Label("Hammer"), row = new Label();
        Button keep = new Button("keep");
        try {
            Stage stage = onFx(() -> {
                TooltipDelay delay = new TooltipDelay(store);
                delay.set(50);
                rate.setTooltip(new Tooltip("the rate"));
                keep.setTooltip(new Tooltip("the button"));
                row.setTooltip(new Tooltip("the row"));
                row.setGraphic(new HBox(60, name, rate, keep));
                Stage window = new Stage();
                window.setScene(new Scene(new StackPane(row), 500, 120));
                delay.watch(window.getScene());
                window.show();
                window.requestFocus();
                return window;
            });
            Thread.sleep(300);
            assertEquals(List.of("the row"), pointAt(name, "the row"));
            assertEquals(List.of("the rate"), pointAt(rate, "the rate"), "also while the one of the row was still to be seen");
            assertEquals(List.of("the button"), pointAt(keep, "the button"), "from one to the next");
            assertEquals(List.of("the row"), pointAt(name, "the row"), "and back again");
            assertEquals(List.of("the rate"), pointAt(rate, "the rate"));
            onFx(() -> {
                stage.close();
                return null;
            });
        } finally {
            store.removeNode();
        }
    }

    @Test void tooltipsFollowTheSettingUnlessTheyChoseTheirOwnWait() throws Exception {
        Preferences store = Preferences.userRoot().node("aitrader-test-tooltip-" + System.nanoTime());
        try {
            onFx(() -> {
                TooltipDelay delay = new TooltipDelay(store);
                assertEquals(TooltipDelay.DEFAULT_MILLIS, delay.millis());

                Button plain = new Button("plain");
                Tooltip plainTip = new Tooltip("plain");
                plain.setTooltip(plainTip);
                Label inner = new Label("inner");
                HBox outer = new HBox(inner);
                Tooltip outerTip = new Tooltip("outer");
                Tooltip.install(outer, outerTip);
                Button slow = new Button("slow");
                Tooltip slowTip = new Tooltip("slow");
                slowTip.setShowDelay(Duration.millis(600));
                slow.setTooltip(slowTip);
                Stage early = new Stage();
                early.setScene(new Scene(new HBox(plain, outer, slow), 300, 60));
                early.show();

                delay.install();
                Button later = new Button("later");
                Tooltip laterTip = new Tooltip("later");
                later.setTooltip(laterTip);
                Stage late = new Stage();
                late.setScene(new Scene(new HBox(later), 200, 60));
                late.show();

                assertEquals(Duration.millis(1000), plainTip.getShowDelay(), "untouched until the mouse arrives");
                move(plain);
                move(inner);
                move(slow);
                move(later);
                assertEquals(Duration.millis(200), plainTip.getShowDelay());
                assertEquals(Duration.millis(200), outerTip.getShowDelay(), "tooltip of a parent");
                assertEquals(Duration.millis(200), laterTip.getShowDelay(), "window opened afterwards");
                assertEquals(Duration.millis(600), slowTip.getShowDelay(), "a chosen wait stays");

                delay.set(50);
                move(plain);
                move(slow);
                assertEquals(Duration.millis(50), plainTip.getShowDelay());
                assertEquals(Duration.millis(600), slowTip.getShowDelay());
                assertEquals(50, new TooltipDelay(store).millis(), "remembered");

                delay.set(99_999);
                assertEquals(TooltipDelay.MAX_MILLIS, delay.millis());
                delay.set(-5);
                assertEquals(0, delay.millis());
                move(plain);
                assertEquals(Duration.ZERO, plainTip.getShowDelay());
                early.close();
                late.close();
                return null;
            });
        } finally {
            store.removeNode();
        }
    }

    private static void move(Node node) {
        Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_MOVED, 5, 5, 5, 5, MouseButton.NONE, 0,
                false, false, false, false, false, false, false, true, false, false, null));
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
