package demo.ui.fx.trading;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.Stagehand;
import javafx.collections.ObservableList;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window "Strategien" in the whole program: its title and chain, and a warrant chosen instead of a share. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class StrategiesOfAWarrantTest {
    @TempDir Path home;

    /** The past of a warrant tells nothing about a rule, and what is usual for it is far too much for its share. */
    @Test void theShareBehindAWarrantIsCheckedAndThePlanBuysTheWarrant() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument share = desk.instrument("DEMO-A"), turbo = desk.instrument("DEMO-TL1");
            pick(desk, share);
            String window = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.STRATEGIES));
            await("the share is checked", StrategiesOfAWarrantTest::checked);
            String ofTheShare = holding();
            assertTrue(link(desk, window).followsFocus(), "it goes along with the list");

            pick(desk, turbo);
            await("the title names the warrant and the share it is about", () -> heading(window).contains(turbo.name()) && heading(window).contains(share.name()));
            Thread.sleep(700);
            await("checked", StrategiesOfAWarrantTest::checked);
            assertEquals(ofTheShare, holding(), "still the five years of the share");

            choose("Zurück in die übliche Spanne");
            press("strategy-to-plan");
            await("the plan is about the share and buys the warrant", () -> text("plan-entry").startsWith("101,9") && onFx(() ->
                    control("plan-summary-what", Label.class).map(label -> label.getText().contains("Turbo")).orElse(false)));
            double entry = number("plan-entry"), stop = number("plan-stop"), target = number("plan-target");
            assertTrue(stop < entry && entry / stop < 1.08, "a stop the share can reach in days, not the swing of the turbo: " + stop);
            assertTrue(target > entry && target / entry < 1.12, "the same with the target: " + target);
            Thread.sleep(400);
            desk.shot("strategies-of-a-warrant.png");
        }
    }

    /** "Strategien prüfen" at a share takes the chart along; a window that keeps its own share is told alone. */
    @Test void theRightClickLeadsToTheOneWindowThatIsOpen() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument share = desk.instrument("DEMO-A"), other = desk.instrument("DEMO-B");
            pick(desk, share);
            check(desk, other);
            await("a window opens and shows it", () -> strategies(desk).size() == 1 && shows(desk, strategies(desk).getFirst(), other));
            String window = strategies(desk).getFirst();
            assertTrue(link(desk, window).followsFocus());

            desk.run(new WorkspaceCommand.LinkPanel(window, null));
            check(desk, share);
            await("its own share changes", () -> shows(desk, window, share));
            assertEquals(1, strategies(desk).size());
        }
    }

    private static void pick(DemoDesk desk, Instrument instrument) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, null));
    }

    private static void check(DemoDesk desk, Instrument instrument) throws Exception {
        InstrumentActions actions = desk.services().find(InstrumentActions.class).orElseThrow();
        onFx(() -> {
            MenuItem item = actions.items(new InstrumentActions.Target(instrument, null, null, PanelKind.WATCHLIST, desk.stage().getScene().getRoot())).stream()
                    .filter(entry -> "Strategien prüfen".equals(entry.getText())).findFirst().orElseThrow();
            item.fire();
            return null;
        });
    }

    private static List<String> strategies(DemoDesk desk) {
        return desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.STRATEGIES).map(PanelState::panelId).toList();
    }

    private static PanelState link(DemoDesk desk, String window) {
        return desk.workspace().state().panel(window).orElseThrow();
    }

    private static boolean shows(DemoDesk desk, String window, Instrument instrument) {
        return desk.workspace().state().selectionOf(window).map(selection -> selection.instrument().sameAs(instrument)).orElse(false);
    }

    private static String heading(String window) {
        return Stagehand.get().read(window, 1, 1, "").lines().findFirst().orElse("");
    }

    private static boolean checked() throws Exception {
        return onFx(() -> !control("strategies-busy", Node.class).map(Node::isVisible).orElse(false)) && !holding().isEmpty();
    }

    /** What simply holding would have brought, as the table says it. */
    private static String holding() throws Exception {
        return onFx(() -> rows().filtered(StrategyRow::holding).stream().map(row -> TradingText.signedPercent(row.result())).findFirst().orElse(""));
    }

    private static void choose(String strategy) throws Exception {
        onFx(() -> {
            StrategyRow row = rows().stream().filter(one -> one.name().equals(strategy)).findFirst().orElseThrow();
            table().getSelectionModel().select(row);
            return null;
        });
    }

    private static ObservableList<StrategyRow> rows() {
        return table().getItems();
    }

    @SuppressWarnings("unchecked")
    private static TableView<StrategyRow> table() {
        return (TableView<StrategyRow>) control("strategies-buy", TableView.class).orElseThrow();
    }

    private static String text(String field) throws Exception {
        return onFx(() -> control(field, TextField.class).map(TextField::getText).orElse(""));
    }

    private static double number(String field) throws Exception {
        return TradingText.parse(text(field)).orElseThrow().doubleValue();
    }
}
