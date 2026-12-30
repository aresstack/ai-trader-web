package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.evidence.PatternCondition;
import com.aresstack.aitrader.application.alerts.AlertDesk;
import com.aresstack.aitrader.application.alerts.AlertRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import demo.ui.fx.DemoDesk;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The alarm for a pattern in the whole running program: set, and after a while away told what has shown. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PatternAlarmTest {
    @TempDir Path home;

    private static AlertDesk desk(DemoDesk program) {
        return program.services().find(AlertDesk.class).orElseThrow();
    }

    /** The words on the cards at the lower right, one string for each. */
    private static List<String> cards(DemoDesk program) throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookupAll(".notice-card").stream()
                .map(card -> String.join(" | ", card.lookupAll(".label").stream().filter(Label.class::isInstance)
                        .map(label -> ((Labeled) label).getText()).filter(text -> text != null && !text.isBlank()).toList())).toList());
    }

    @Test void whatShowedWhileTheProgramWasOffIsToldAtTheNextStart() throws Exception {
        try (DemoDesk program = DemoDesk.open(home, "2026-02-02T16:00:00Z")) {
            AlertKind kind = desk(program).kinds().find(PatternCondition.KIND).orElseThrow();
            Instrument share = program.instrument("DEMO-A");
            assertTrue(kind.unavailable(share).isEmpty());
            desk(program).add(AlertRequest.of(share, null, kind.read(Map.of(PatternCondition.KIND, "sell"))).repeating());
            Alert alert = desk(program).add(AlertRequest.of(share, null, kind.read(Map.of())).repeating());
            assertEquals(share.name() + " Kaufmuster im Tageschart", alert.line());
            await("both are watched", () -> desk(program).views().stream().filter(view -> view.alert().instrument() != null)
                    .allMatch(view -> view.spot() != null && view.alert().memory().get("closed").isPresent()));
            assertTrue(desk(program).all().stream().noneMatch(Alert::unseen), "what was there already is no news");
        }
        try (DemoDesk program = DemoDesk.open(home, "2026-05-04T16:00:00Z")) {
            await("the card is up", () -> cards(program).stream().anyMatch(card -> card.contains("während du weg warst")));
            Thread.sleep(400);
            program.shot("pattern-alarm.png");
            String told = String.join("\n", cards(program));
            assertTrue(told.contains("zeigt") && told.contains("muster: "), told);
        }
    }
}
