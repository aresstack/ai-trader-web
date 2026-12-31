package demo.ui.fx.ui;

import com.aresstack.aitrader.application.port.Subscription;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.stage.Window;
import javafx.util.Duration;

import java.util.function.Supplier;

/**
 * What a part of a window needs only while the window is there: a clock that ticks, an ear at a setting of the whole
 * program. JavaFX and the setting outlive the window, and with either of them the window would stay in memory.
 */
public final class WhileShown {
    private WhileShown() {
    }

    /** Does something at a steady pace from the opening of the window to its closing. */
    public static void every(Node node, Duration pace, Runnable task) {
        Timeline clock = new Timeline(new KeyFrame(pace, event -> task.run()));
        clock.setCycleCount(Animation.INDEFINITE);
        listen(node, () -> {
            clock.play();
            return clock::stop;
        });
    }

    /** @param listen begins to listen and hands over what ends it; done anew each time the window opens */
    public static void listen(Node node, Supplier<Subscription> listen) {
        Subscription[] end = new Subscription[1];
        shown(node).subscribe(shown -> {
            if (end[0] != null) end[0].close();
            end[0] = shown ? listen.get() : null;
        });
    }

    private static ObservableValue<Boolean> shown(Node node) {
        return node.sceneProperty().flatMap(Scene::windowProperty).flatMap(Window::showingProperty).orElse(false);
    }
}
