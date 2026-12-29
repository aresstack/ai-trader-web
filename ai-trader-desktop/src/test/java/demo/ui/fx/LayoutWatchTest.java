package demo.ui.fx;

import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * A request to arrange a part of a window is lost when it is made while the pane above is being laid out and
 * has dealt with that part already. The watch finds such a part.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LayoutWatchTest {
    private Stage stage;

    @BeforeEach void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    @AfterEach void close() throws Exception {
        fx(() -> {
            if (stage != null) stage.close();
            return null;
        });
    }

    @Test void aPaneLeftWaitingIsFoundAndOneThatIsArrangedIsNot() throws Exception {
        Label text = new Label("alt");
        int[] passes = {0};
        StackPane first = new StackPane(text);
        first.getStyleClass().add("first");
        // Changes what stands in the pane beside it during its own layout pass, when that pane is done already.
        StackPane second = new StackPane() {
            @Override protected void layoutChildren() {
                text.setText("Lauf " + ++passes[0]);
                super.layoutChildren();
            }
        };
        HBox row = new HBox(first, second);
        row.getStyleClass().add("row");
        StackPane root = new StackPane(row);
        show(root, 400, 300);
        frames(3);
        fx(() -> {
            assertEquals(List.of(), LayoutWatch.waiting(root), "nothing waits in a window at rest");
            // As when the content of the second pane changed: the request goes up, the next pass comes down.
            second.requestLayout();
            return null;
        });
        frames(3);
        fx(() -> {
            assertEquals(List.<Parent>of(first), LayoutWatch.waiting(root), "the pane left waiting");
            assertEquals("StackPane[root] / HBox[row] / StackPane[first]", LayoutWatch.place(first));
            return null;
        });
    }

    private void show(Parent root, double width, double height) throws Exception {
        fx(() -> {
            stage = new Stage();
            stage.setScene(new Scene(root instanceof Pane ? root : new StackPane(root), width, height));
            stage.show();
            return null;
        });
    }

    /** Wait until so many whole frames have been put together. */
    private static void frames(int count) throws Exception {
        CountDownLatch drawn = new CountDownLatch(1);
        fx(() -> {
            new AnimationTimer() {
                private int started;

                @Override public void handle(long now) {
                    if (++started <= count) return;
                    stop();
                    drawn.countDown();
                }
            }.start();
            return null;
        });
        assertTrue(drawn.await(10, TimeUnit.SECONDS), "frames are put together");
    }

    private static <T> T fx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
