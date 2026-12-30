package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.background.BackgroundModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.application.notify.Notifications;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Threshold;
import com.aresstack.aitrader.domain.trading.derivative.Expectation;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.ui.Ui;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hypotheses in the running program: read, stated from names alone, and followed to the warrants that suit them. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class HypothesesInProgramTest {
    @TempDir Path home;
    private DemoDesk program;
    private Insights insights;
    private String window;

    @BeforeEach void open() throws Exception {
        program = DemoDesk.open(home);
        insights = program.services().find(Insights.class).orElseThrow();
        window = Stagehand.get().open(PanelKind.INSIGHT.label(), "");
        program.run(new WorkspaceCommand.MaximizePanel(window, true));
        onFx(() -> {
            control("analysis-tabs", TabPane.class).orElseThrow().getSelectionModel().select(1);
            return null;
        });
        await("the prices since, without a click", () -> texts("hypothesis-courses").contains("erwartet"));
    }

    @AfterEach void close() throws Exception {
        program.close();
    }

    @Test void oneIsStatedFromNamesAloneAndIsMeasuredAtOnce() throws Exception {
        press("hypothesis-add");
        await("the dialog", () -> onFx(() -> control("hypothesis-name", TextField.class).isPresent()));
        onFx(() -> {
            control("hypothesis-name", TextField.class).orElseThrow().setText("Teure Energie belastet die Chemie");
            control("hypothesis-direction", MenuButton.class).orElseThrow().getItems().get(2).fire();
            return null;
        });
        search("Demo Chemie");
        await("found by its name", () -> texts("hypothesis-securities").contains("Demo Chemie"));
        await("its last price is known", () -> onFx(() -> {
            control("hypothesis-threshold-measure", MenuButton.class).orElseThrow().getItems().get(2).fire();
            return !control("hypothesis-threshold-value", TextField.class).orElseThrow().getPromptText().equals("Kurs");
        }));
        onFx(() -> {
            control("hypothesis-threshold-value", TextField.class).orElseThrow().setText("90");
            return null;
        });
        press("hypothesis-threshold-add");
        press("hypothesis-save");
        await("on the page", () -> onFx(() -> control("hypothesis-title", Label.class).orElseThrow().getText()).equals("Teure Energie belastet die Chemie"));
        await("what speaks for it", () -> !texts("hypothesis-for").isEmpty());
        Hypothesis stated = insights.hypotheses().stream().filter(hypothesis -> hypothesis.title().startsWith("Teure Energie")).findFirst().orElseThrow();
        assertEquals("Demo Chemie AG", stated.instruments().getFirst().name());
        assertTrue(texts("hypothesis-refuted").startsWith("Widerlegt, wenn\nDemo Chemie AG schließt über 90,00"), texts("hypothesis-refuted"));
        await("stated today, so there is nothing to measure yet", () -> texts("hypothesis-courses").contains("Seitdem liegt kein Schlusskurs vor"));
        assertEquals(0, program.services().find(BackgroundModel.class).orElseThrow().today().items().size(), "none of this has cost anything");
        String read = program.call("insight_hypothesis", Map.of("hypothesis", stated.id()));
        assertTrue(read.contains("Teure Energie belastet die Chemie") && read.contains("Demo Chemie AG schließt über 90"), read);
    }

    @Test void ofAWarrantThatFitsTwoSharesTheUserNamesTheOneThatIsMeant() throws Exception {
        Instrument warrant = program.instrument("DEMO-DC5");
        ProductLinks links = program.services().find(ProductLinks.class).orElseThrow();
        assertFalse(links.await(warrant, Duration.ofSeconds(10)).known());
        press("hypothesis-add");
        await("the dialog", () -> onFx(() -> control("hypothesis-search", TextField.class).isPresent()));
        search("DEMO05");
        await("the question", () -> onFx(() -> control("hypothesis-underlying-choice", ComboBox.class).filter(choice -> Ui.inSight(choice) && choice.getItems().size() == 2).isPresent()));
        assertEquals("", texts("hypothesis-securities"), "the warrant itself is no company");
        String share = onFx(() -> {
            ComboBox<?> choice = control("hypothesis-underlying-choice", ComboBox.class).orElseThrow();
            choice.getSelectionModel().select(0);
            return ((Instrument) choice.getItems().getFirst()).name();
        });
        await("the share", () -> texts("hypothesis-securities").equals(share));
        assertEquals(share, links.find(warrant).subject().name(), "nobody is asked for it a second time");
        onFx(() -> {
            control("hypothesis-search", TextField.class).orElseThrow().getScene().getWindow().hide();
            return null;
        });
    }

    /** The first hit is taken with the Enter key. */
    private static void search(String words) throws Exception {
        onFx(() -> {
            TextField search = control("hypothesis-search", TextField.class).orElseThrow();
            search.requestFocus();
            search.setText(words);
            search.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
    }

    @Test void fromAHypothesisItIsOneClickToWarrantsThatSuitIt() throws Exception {
        List<String> before = panels();
        onFx(() -> {
            ((ButtonBase) control("hypothesis-courses", Node.class).orElseThrow().lookup(".icon-button")).fire();
            return null;
        });
        await("the window for warrants", () -> panels().size() > before.size() && panels().stream().anyMatch(panel -> panel.startsWith(PanelKind.WARRANTS.name())));
        await("falling prices are asked for", () -> onFx(() -> control("finder-view", ComboBox.class).filter(view -> view.getValue() == Expectation.View.FALLS).isPresent()));
        // Stated three months ago for half a year, so three months are left.
        await("until the day the hypothesis is good for", () -> onFx(() -> control("finder-term", TextField.class).filter(term -> term.getText().equals("in 3 Monaten")).isPresent()));
    }

    @Test void aNoticeThatOneIsRefutedLeadsToIt() throws Exception {
        Instrument share = program.context().overview().findInstruments("Demo Chemie").instruments().getFirst();
        Hypothesis.Security security = new Hypothesis.Security(share.isin(), share.id(), "Demo Chemie AG");
        Hypothesis stated = insights.save(new Hypothesis("", 0, "Teure Energie belastet die Chemie", "", Hypothesis.Direction.FALLING, List.of(), List.of(), List.of(security), "1 Jahr",
                List.of(new Threshold(security, Threshold.Measure.PRICE, false, new BigDecimal("5000")).wording()), Hypothesis.State.OPEN, Hypothesis.Origin.MANUAL, insights.now().minus(Duration.ofDays(60))));
        onFx(() -> {
            control("analysis-tabs", TabPane.class).orElseThrow().getSelectionModel().select(0);
            return null;
        });
        program.services().find(InsightUpkeep.class).orElseThrow().upkeep();
        Notice told = program.services().find(Notifications.class).orElseThrow().recent().stream().filter(notice -> notice.id().equals("hypothesis-" + stated.id())).findFirst().orElseThrow();
        assertEquals("Spricht gegen „Teure Energie belastet die Chemie“", told.title());
        assertTrue(told.text().startsWith("Demo Chemie AG schließt unter 5.000,00 "), told.text());
        told.open().run();
        await("the window shows it", () -> onFx(() -> control("hypothesis-title", Label.class).filter(title -> title.getText().equals(stated.title())).isPresent()));
        await("with what has happened", () -> texts("hypothesis-refuted").contains("Eingetreten am "));
        assertTrue(texts("hypothesis-list").contains("Ein Kriterium dagegen ist eingetreten"));
    }

    // ── What is on screen ───────────────────────────────────────

    private List<String> panels() throws Exception {
        return onFx(() -> program.workspace().state().panels().stream().map((PanelState panel) -> panel.kind().name() + " " + panel.panelId()).toList());
    }

    private static String texts(String id) throws Exception {
        return onFx(() -> control(id, Node.class).map(node -> node.lookupAll(".label").stream().filter(Label.class::isInstance).map(label -> ((Label) label).getText())
                .filter(text -> text != null && !text.isEmpty()).collect(Collectors.joining("\n"))).orElse(""));
    }
}
