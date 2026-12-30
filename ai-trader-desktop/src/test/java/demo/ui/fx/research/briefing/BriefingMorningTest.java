package demo.ui.fx.research.briefing;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import demo.ui.fx.DemoDesk;
import javafx.scene.Node;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** The page before breakfast: no exchange has opened yet. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class BriefingMorningTest {
    @Test void beforeTheOpeningTheLastTradingDayIsShown(@TempDir Path home) throws Exception {
        // Tuesday, twenty to seven in Germany.
        DemoDesk desk = DemoDesk.open(home, "2026-03-03T05:40:00Z");
        try {
            for (String security : new String[]{"DEMO-A", "DEMO-RLBN"}) {
                String panel = desk.run(WorkspaceCommand.OpenInstrumentPanel.of(PanelKind.STOCK_BRIEFING, desk.instrument(security), null));
                await("the course of Monday for " + security, () -> onFx(() -> desk.stage().getScene().getRoot().lookup("#briefing-" + panel + " .curve-box") instanceof CurveBox box
                        && box.period().value() == CurvePeriod.DAY && box.curve().course().points().size() > 20));
                String empty = onFx(() -> {
                    Node box = desk.stage().getScene().getRoot().lookup("#briefing-" + panel + " .curve-box");
                    return box.lookupAll(".label").stream().filter(Node::isVisible).map(label -> ((Labeled) label).getText()).filter(text -> text != null && text.contains("Kein Kurs")).findFirst().orElse("");
                });
                assertEquals("", empty);
            }
        } finally {
            desk.close();
        }
    }
}
