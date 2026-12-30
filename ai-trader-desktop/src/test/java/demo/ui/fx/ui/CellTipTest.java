package demo.ui.fx.ui;

import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/** One tooltip for all cells, made when the mouse comes. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CellTipTest {
    @BeforeAll static void startFx() {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
    }

    private static void enter(Label cell) {
        Event.fireEvent(cell, new MouseEvent(cell, cell, MouseEvent.MOUSE_ENTERED, 2, 2, 2, 2, MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
    }

    @Test void theCellUnderTheMouseSaysWhatItIsAboutNow() throws Exception {
        FutureTask<Void> work = new FutureTask<>(() -> {
            CellTip tips = new CellTip();
            Label first = new Label("81 %"), second = new Label("–");
            String[] reason = {"In 5 % der Fälle"};
            tips.on(first, () -> reason[0]);
            tips.on(second, () -> null);
            assertNull(first.getTooltip(), "nothing is made before the mouse comes");

            enter(first);
            assertEquals("In 5\u00a0% der Fälle", first.getTooltip().getText(), "a figure and its unit stay on one line");
            var made = first.getTooltip();
            enter(second);
            assertNull(second.getTooltip(), "nothing to say");
            reason[0] = "In 6 Fällen";
            enter(first);
            assertSame(made, first.getTooltip());
            assertEquals("In 6 Fällen", made.getText());
            reason[0] = "";
            enter(first);
            assertNull(first.getTooltip(), "the cell shows something else now that needs no words");
            return null;
        });
        Platform.runLater(work);
        work.get(60, TimeUnit.SECONDS);
    }
}
