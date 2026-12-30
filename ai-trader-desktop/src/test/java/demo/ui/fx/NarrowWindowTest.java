package demo.ui.fx;

import com.aresstack.aitrader.application.workspace.PanelBounds;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.ui.IconButton;
import demo.ui.fx.ui.PanelHeader;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.robot.Robot;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.CleanupMode;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A chart made as narrow as it goes, in the assembled application. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NarrowWindowTest {
    /** Not deleted: a program just closed may still write its caches for a moment. */
    @TempDir(cleanup = CleanupMode.NEVER) Path home;
    private DemoDesk desk;

    @AfterEach void stop() throws Exception {
        if (desk != null) desk.close();
    }

    @Test void thePriceIsInTheCardUnderTheCodeAndMovesOnThere() throws Exception {
        desk = DemoDesk.open(home);
        PanelState chart = onFx(() -> desk.workspace().state().panelOfKind(PanelKind.CHART).orElseThrow());
        String code = "instrument-code-" + chart.panelId();
        await("the chart has a price", () -> onFx(() -> price("chart-title-price").filter(text -> text.contains("EUR")).isPresent()));
        assertEquals(List.of("Optionen", "Aktualisieren", "Abdocken", "Maximieren", "Minimieren", "Schließen"), buttons(code));

        desk.run(new WorkspaceCommand.MovePanel(chart.panelId(), new PanelBounds(40, 40, 200, 320)));
        await("only what is needed is left", () -> buttons(code).equals(List.of("Optionen", "Minimieren", "Schließen")));
        assertEquals(Optional.empty(), onFx(() -> price("chart-title-price")), "the price has no room");

        Bounds place = onFx(() -> {
            Node link = DemoDesk.control(code, Node.class).orElseThrow();
            return link.localToScreen(link.getLayoutBounds());
        });
        onFx(() -> {
            new Robot().mouseMove(place.getCenterX(), place.getCenterY());
            return null;
        });
        await("the card says what the bar cannot", () -> onFx(() -> price("chart-card-price").filter(text -> text.contains("EUR")).isPresent()));
        assertTrue(onFx(() -> Window.getWindows().stream().anyMatch(window -> window instanceof Popup popup && popup.isShowing()
                && popup.getScene().lookup("#chart-card-change-box") != null)), "with the change of the day");

        Instrument shown = onFx(() -> desk.workspace().instrument(chart.selectionGroup()).orElseThrow());
        desk.price(shown, "87.65");
        await("the price moves on in the open card", () -> onFx(() -> price("chart-card-price").filter(text -> text.startsWith("87,65")).isPresent()));
    }

    private static Optional<String> price(String id) {
        return DemoDesk.control(id, Label.class).map(Label::getText);
    }

    /** The buttons of the window's title bar somebody sees, from left to right. */
    private static List<String> buttons(String code) throws Exception {
        return onFx(() -> {
            Node bar = DemoDesk.control(code, Node.class).orElseThrow();
            while (!(bar instanceof PanelHeader)) bar = bar.getParent();
            return bar.lookupAll(".icon-button").stream().filter(IconButton.class::isInstance).filter(NarrowWindowTest::seen)
                    .sorted(Comparator.comparingDouble(button -> button.localToScene(0, 0).getX()))
                    .map(button -> ((IconButton) button).getTooltip().getText().replace(" (in die Statusleiste)", ""))
                    .filter(name -> List.of("Optionen", "Aktualisieren", "Abdocken", "Maximieren", "Minimieren", "Schließen").contains(name)).toList();
        });
    }

    private static boolean seen(Node node) {
        for (Node at = node; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }
}
