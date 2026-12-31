package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.screener.CollectedDays;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.ui.EmptyState;
import javafx.event.ActionEvent;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TitledPane;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The window "Auswertung" in the whole program: it opens with a result, and other rules for selling change it with a click. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EvaluationInProgramTest {
    @TempDir Path home;

    @Test void itOpensWithAResultAndAnotherStopChangesEverythingWithOneClick() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            pick(desk, desk.instrument("DEMO-A"));
            String window = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.EVALUATION));
            await("a result without a single setting", EvaluationInProgramTest::ready);
            Stagehand.get().maximise(window, true);
            String before = text("evaluation-result"), stop = cell("5 %", 0);
            assertEquals(before, amount(chosen(0)), "the chosen way of selling is what the large figure tells");
            assertFalse(onFx(() -> control("evaluation-reset", Node.class).isPresent()), "nothing is changed yet");

            sell("5 %", 0);
            await("the stop counts", () -> ready() && chosen(0).startsWith("5 %") && text("evaluation-sentence").contains("Verkauft wird 5 % unter dem Kaufkurs"));
            assertEquals(amount(stop), text("evaluation-result"), "exactly what the choice had promised");

            // A value of one's own stands among the others and is used at once.
            type("sell-own-days", "33");
            await("the own holding time counts", () -> ready() && chosen(2).startsWith("33 Tage") && text("evaluation-sentence").contains("nach 33 Börsentagen"));
            type("sell-own-stop", "250");
            assertTrue(onFx(() -> control("sell-own-stop", TextField.class).orElseThrow().getStyleClass().contains("invalid")), "nothing can fall by more than everything");
            assertTrue(chosen(0).startsWith("5 %"));

            // Every purchase, the picture and the table belong together.
            onFx(() -> {
                control("evaluation-purchases-fold", TitledPane.class).orElseThrow().setExpanded(true);
                control("evaluation-details-fold", TitledPane.class).orElseThrow().setExpanded(true);
                return null;
            });
            Thread.sleep(400);
            desk.shot("evaluation-in-program.png");
            int rows = onFx(() -> purchases().getItems().size());
            assertEquals("Käufe (" + rows + ")", onFx(() -> control("evaluation-purchases-fold", TitledPane.class).orElseThrow().getText()));
            onFx(() -> {
                purchases().getSelectionModel().select(0);
                return null;
            });
            assertEquals(rows - 1, onFx(() -> money().picked()), "the newest purchase stands first in the table and last in the picture");
            onFx(() -> {
                mouse(money(), MouseEvent.MOUSE_MOVED, 0.5);
                return null;
            });
            assertTrue(onFx(() -> money().cardText()).contains("Strategie ") && onFx(() -> money().cardText()).contains("Halten "), "the mouse reads both amounts");

            press("evaluation-reset");
            await("as the strategy sells itself", () -> ready() && text("evaluation-result").equals(before));
            assertTrue(chosen(0).startsWith("ohne Stopp") && chosen(2).startsWith("beliebig lange"));
        }
    }

    /** The past of a warrant is unknown: a typical one on its share is calculated, and the plan buys the one that was chosen. */
    @Test void aWarrantIsLookedAtThroughItsShareAndThePlanTakesTheRulesAlong() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            Instrument share = desk.instrument("DEMO-A"), turbo = desk.instrument("DEMO-TL1");
            pick(desk, turbo);
            String window = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.EVALUATION));
            await("a result", EvaluationInProgramTest::ready);
            assertTrue(heading(window).contains(turbo.name()) && heading(window).contains(share.name()), heading(window));
            assertTrue(desk.workspace().state().panel(window).orElseThrow().followsFocus());
            Stagehand.get().maximise(window, true);

            // What an advisor reads and sets is what the user sees.
            String read = Stagehand.get().read(window, 5, 5, "");
            assertTrue(read.contains("Stopp = ohne Stopp: "), read);
            desk.call("view_set", Map.of("panel", window, "setting", "Stopp", "value", "8 %"));
            await("the stop counts", () -> ready() && chosen(0).startsWith("8 %"));
            Stagehand.get().maximise(window, false);

            press("evaluation-to-plan");
            await("the plan is about the share and buys the warrant", () -> text("plan-entry").startsWith("101,9") && text("plan-summary-what").contains("Turbo"));
            double entry = number("plan-entry"), stop = number("plan-stop");
            assertEquals(entry * 0.92, stop, 0.011, "eight percent below the entry, as it was tried out");
        }
    }

    @Test void strategiesLeadsOverWithTheSameStrategyAndTheSameYears() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            pick(desk, desk.instrument("DEMO-A"));
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.STRATEGIES));
            await("checked", () -> onFx(() -> !control("strategies-busy", Node.class).map(Node::isVisible).orElse(false)) && !text("strategy-result").isBlank());
            onFx(() -> {
                TableView<StrategyRow> table = strategies();
                table.getSelectionModel().select(table.getItems().stream().filter(row -> row.name().equals("Rücksetzer im Aufwärtstrend")).findFirst().orElseThrow());
                return null;
            });
            String judged = text("strategy-judgement");
            assertFalse(judged.isBlank());
            press("strategy-try-out");
            await("the evaluation shows this strategy", () -> ready() && "Rücksetzer im Aufwärtstrend".equals(onFx(() -> choice("evaluation-strategy-choice").getText())));
            assertEquals(1, desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.EVALUATION).map(PanelState::panelId).toList().size());
            // With the share itself both windows calculate the same.
            onFx(() -> {
                control("evaluation-paper", ChoiceMenu.class).orElseThrow().getItems().stream().filter(item -> "Aktie".equals(item.getText())).findFirst().orElseThrow().fire();
                return null;
            });
            await("with the share", () -> ready() && !text("evaluation-sentence").contains("Laufzeit"));
            assertEquals(judged, text("evaluation-judgement"));
        }
    }

    /** Without a login the window says what it waits for instead of asking for a share, and afterwards the result comes by itself. */
    @Test void whatIsMissingWithoutALoginComesByItselfAfterIt() throws Exception {
        try (DemoDesk desk = DemoDesk.signedOut(home)) {
            String window = desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.EVALUATION)), waiting = "instrument-empty-" + window;
            await("it waits for the share it knows already", () -> onFx(() -> control(waiting, Node.class).isPresent()));
            assertEquals(List.of(DemoMarket.UNDERLYING.name(), "Wird geladen, sobald du angemeldet bist."), onFx(() -> control(waiting, VBox.class).orElseThrow().getChildren().stream()
                    .filter(node -> node instanceof Label && node.isVisible()).map(node -> ((Label) node).getText()).toList()));
            desk.login();
            await("the result comes by itself", EvaluationInProgramTest::ready);

            // Opened without the connection it takes the prices the program has collected, and all the others after the login.
            String isin = desk.workspace().state().selectionOf(window).orElseThrow().instrument().isin();
            await("the program collects them in the background", () -> desk.services().find(DailyHistory.class).orElseThrow().stored(isin, HomeMarket.GERMANY).isPresent());
            signOut(desk);
            assertTrue(ready(), "what was there stays");
            CollectedDays.keepNewest(desk, home, HomeMarket.GERMANY, isin, 400);
            window = again(desk, window);
            await("a result from the time at hand, a year", () -> ready() && meaning().endsWith("in einem Jahr"));
            desk.login();
            await("all five years by themselves", () -> ready() && meaning().endsWith("in 5 Jahren"));

            // Nothing was collected for this one, so it says what is missing.
            pick(desk, DemoMarket.TWIN_A);
            String other = window;
            await("the other share", () -> ready() && heading(other).contains(DemoMarket.TWIN_A.name()));
            signOut(desk);
            again(desk, window);
            await("nothing to calculate with", () -> onFx(() -> empty().isVisible() && empty().text().equals("Tageskurse gibt es, sobald du angemeldet bist.")));
            desk.shot("evaluation-signed-out.png");
            onFx(() -> {
                Button login = (Button) empty().lookup(".empty-action");
                assertEquals("Anmelden", login.getText());
                login.fire();
                return null;
            });
            await("the result comes by itself again", EvaluationInProgramTest::ready);
        }
    }

    /** Every booking and the replays with all their settings are one entry of the menu away, beside the desk. */
    @Test void bookingsAndExactReplaysOpenFromTheMenu() throws Exception {
        try (DemoDesk desk = DemoDesk.open(home)) {
            pick(desk, desk.instrument("DEMO-A"));
            desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.EVALUATION));
            await("a result", EvaluationInProgramTest::ready);
            for (int i = 0; i < 2; i++) onFx(() -> {
                control("evaluation-view", EvaluationView.class).orElseThrow().options().stream().filter(item -> "evaluation-records".equals(item.getId())).findFirst().orElseThrow().fire();
                return null;
            });
            assertEquals(1, onFx(() -> books().size()), "asked for again it comes to the front");
            RecordsView books = onFx(() -> books().get(0));

            onFx(() -> {
                books.previewFile("umsaetze.csv", HistoryFixtures.windows(HistoryFixtures.turnoverOverview()));
                return null;
            });
            await("a preview", () -> onFx(() -> books.lookup("#history-commit") instanceof Button commit && !commit.isDisabled()));
            look(books, "records-preview.png");
            onFx(() -> {
                ((Button) books.lookup("#history-commit")).fire();
                return null;
            });
            await("the bookings instead of the preview", () -> onFx(() -> !table(books, "#history-groups").getItems().isEmpty() && !books.lookup("#history-preview").isVisible()));
            onFx(() -> {
                table(books, "#history-groups").getSelectionModel().select(0);
                return null;
            });
            look(books, "records-real.png");
            assertFalse(onFx(() -> table(books, "#history-legs").getItems().isEmpty()), "the bookings of the trade chosen");
            assertEquals("Verkauft, das Älteste zuerst: 100 Stück vom Kauf am 02.02.2026, bezahlt 200,00 €; 20 Stück vom Kauf am 04.02.2026, bezahlt 60,00 €.",
                    onFx(() -> ((TextArea) books.lookup("#history-notes")).getText().lines().findFirst().orElse("")));

            tab(books, "records-tab-runs");
            onFx(() -> {
                ((TextField) books.lookup("#run-test-from")).setText("01.03.2025");
                ((TextField) books.lookup("#run-test-to")).setText("27.02.2026");
                ((Button) books.lookup("#run-start")).fire();
                return null;
            });
            await("the run ends and says so by itself", () -> onFx(() -> !table(books, "#run-reports").getItems().isEmpty()
                    && ((Label) books.lookup("#records-status")).getText().equals("Der Rücktest ist fertig.")));
            look(books, "records-runs.png");
            tab(books, "records-tab-shadow");
            look(books, "records-shadow.png");

            onFx(() -> {
                books.getScene().getWindow().hide();
                return null;
            });
            assertTrue(onFx(() -> books().isEmpty()));
        }
    }

    private static List<RecordsView> books() {
        return Window.getWindows().stream().filter(Window::isShowing).map(window -> window.getScene().getRoot().lookup("#records-view")).filter(RecordsView.class::isInstance)
                .map(RecordsView.class::cast).toList();
    }

    private static TableView<?> table(RecordsView books, String id) {
        return (TableView<?>) books.lookup(id);
    }

    private static void tab(RecordsView books, String id) throws Exception {
        onFx(() -> {
            TabPane tabs = (TabPane) books.lookup("#records-tabs");
            tabs.getSelectionModel().select(tabs.getTabs().stream().filter(tab -> id.equals(tab.getId())).findFirst().orElseThrow());
            return null;
        });
        Thread.sleep(300);
    }

    private static void look(RecordsView books, String name) throws Exception {
        Thread.sleep(400);
        onFx(() -> {
            UiPreview.write(books.getScene().getRoot(), name);
            return null;
        });
    }

    private static String again(DemoDesk desk, String window) throws Exception {
        desk.run(new WorkspaceCommand.ClosePanel(window));
        return desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.EVALUATION));
    }

    /** What stands below the large result. */
    private static String meaning() throws Exception {
        return onFx(() -> control("evaluation-result", Node.class).map(value -> ((Label) value.getParent().lookup(".caption")).getText()).orElse("")).replace('\u00a0', ' ');
    }

    private static void signOut(DemoDesk desk) throws Exception {
        onFx(() -> {
            desk.context().connection().disconnect();
            return null;
        });
        await("signed out", () -> onFx(() -> desk.context().connection().state() == ConnectionController.State.DISCONNECTED));
    }

    private static void pick(DemoDesk desk, Instrument instrument) throws Exception {
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, instrument, null));
    }

    private static String heading(String window) {
        return Stagehand.get().read(window, 1, 1, "").lines().findFirst().orElse("");
    }

    private static boolean ready() throws Exception {
        return onFx(() -> !control("evaluation-busy", Node.class).map(Node::isVisible).orElse(false)) && text("evaluation-result").contains("€");
    }

    /** With ordinary spaces: in a sentence a number does not leave its unit. */
    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Node.class).map(node -> node instanceof Label label ? label.getText() : node instanceof TextField field ? field.getText() : "").orElse(""))
                .replace('\u00a0', ' ');
    }

    private static double number(String id) throws Exception {
        return TradingText.parse(text(id)).orElseThrow().doubleValue();
    }

    private static EmptyState empty() {
        return (EmptyState) control("evaluation-view", EvaluationView.class).orElseThrow().lookup("#evaluation-empty");
    }

    private static MoneyChart money() {
        return control("evaluation-money", MoneyChart.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static TableView<Object> purchases() {
        return control("evaluation-purchases", TableView.class).orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static TableView<StrategyRow> strategies() {
        return (TableView<StrategyRow>) control("strategies-buy", TableView.class).orElseThrow();
    }

    private static ChoiceMenu<?> choice(String id) {
        return control(id, ChoiceMenu.class).orElseThrow();
    }

    /** The cells of one row of ways to sell: 0 stop, 1 target, 2 holding time, 3 signal. */
    private static List<ToggleButton> cells(int row) {
        return control("sell-rules", Node.class).orElseThrow().lookupAll(".sell-cell").stream().map(ToggleButton.class::cast)
                .filter(cell -> javafx.scene.layout.GridPane.getRowIndex(cell) == row).toList();
    }

    private static String chosen(int row) throws Exception {
        return onFx(() -> cells(row).stream().filter(ToggleButton::isSelected).map(ToggleButton::getText).findFirst().orElse(""));
    }

    private static String cell(String start, int row) throws Exception {
        return onFx(() -> cells(row).stream().map(ToggleButton::getText).filter(text -> text.startsWith(start)).findFirst().orElseThrow());
    }

    private static String amount(String cell) {
        return cell.substring(cell.indexOf(": ") + 2);
    }

    private static void sell(String start, int row) throws Exception {
        onFx(() -> {
            cells(row).stream().filter(cell -> cell.getText().startsWith(start)).findFirst().orElseThrow().fire();
            return null;
        });
    }

    private static void type(String id, String text) throws Exception {
        onFx(() -> {
            TextField field = control(id, TextField.class).orElseThrow();
            field.setText(text);
            field.fireEvent(new ActionEvent());
            return null;
        });
    }

    private static void mouse(Node node, javafx.event.EventType<MouseEvent> type, double part) {
        Point2D at = node.localToScene(node.getLayoutBounds().getWidth() * part, node.getLayoutBounds().getHeight() / 2);
        node.fireEvent(new MouseEvent(type, at.getX(), at.getY(), at.getX(), at.getY(), MouseButton.NONE, 0, false, false, false, false, false, false, false, true, false, true, null));
    }
}
