package demo.ui.fx.ui;

import demo.ui.fx.toolwindow.Icons;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a window without content says stays readable however low it is: the symbol leaves first. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EmptyStateTest {
    @BeforeAll static void toolkit() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started it.
        }
    }

    @Test void theSymbolLeavesBeforeALinkBelowTheSentence() throws Exception {
        onFx(() -> {
            EmptyState empty = new EmptyState(Icons.CLOCK, "Was der Emittent verkauft, veröffentlicht er nicht.");
            Hyperlink link = new Hyperlink("Umsätze von Demo Industrie zeigen");
            empty.getChildren().add(link);
            StackPane root = new StackPane(empty);
            new Scene(root, 440, 200);
            layout(root, 200);
            assertTrue(empty.lookup(".empty-symbol").isVisible());
            layout(root, 64);
            assertFalse(empty.lookup(".empty-symbol").isVisible(), "no room for all three");
            assertTrue(link.getBoundsInParent().getMaxY() <= 64 && link.getBoundsInParent().getMinY() > 0, () -> "the link stays inside: " + link.getBoundsInParent());
            // A link nobody needs takes no room.
            link.setManaged(false);
            link.setVisible(false);
            layout(root, 64);
            assertTrue(empty.lookup(".empty-symbol").isVisible());
            return null;
        });
    }

    private static void layout(StackPane root, double height) {
        root.resize(440, height);
        root.applyCss();
        // The symbol comes and goes while the pane is laid out; the next pass knows where everything stands.
        for (int k = 0; k < 2; k++) {
            root.requestLayout();
            root.layout();
        }
    }
}
