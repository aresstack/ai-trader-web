package demo.ui.fx.research.lab;

import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.CalculationStore;
import com.aresstack.aitrader.application.python.Calculations;
import com.aresstack.aitrader.application.python.PythonLook;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonRoom;
import com.aresstack.aitrader.application.python.PythonScript;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import javafx.application.Platform;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.FutureTask;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The window „Forschungslabor“ with a room in which the test says what a script brings out, and when. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LabPanelTest {
    private final Room room = new Room();
    private final AtomicInteger width = new AtomicInteger();
    private final Calculations calculations = new Calculations(room, new Memory(), DemoLab.CLOCK, () -> PythonLook.DARK.withWidth(width.get()));
    private LabPanel panel;
    private Stage stage;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void open() throws Exception {
        onFx(() -> {
            panel = new LabPanel(calculations, width::set);
            stage = new Stage();
            stage.setScene(new Scene(new BorderPane(panel.node()), 700, 500));
            stage.show();
            return null;
        });
        await("the kept results are read", () -> empty() != null);
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            panel.close();
            stage.close();
            return null;
        });
        calculations.close();
    }

    @Test void whatAnAdvisorCalculatesAppearsByItself() throws Exception {
        assertEquals("Noch keine Auswertung", empty());
        Thread advisor = advisor("Welche Werte laufen gemeinsam?", "closes.corr()");
        await("the script's name while it runs", () -> "Welche Werte laufen gemeinsam?".equals(empty()));
        assertFalse(node("lab-stop").getParent().isVisible(), "said once is enough");

        room.answers.add(report(table("Korrelation"), new PythonReport.Text("Zwei laufen fast gleich.\n")));
        advisor.join();
        await("the result", () -> texts().contains("Korrelation"));
        assertNull(empty());
        assertTrue(texts().contains("Zwei laufen fast gleich."), texts().toString());
        assertTrue(texts().stream().anyMatch(text -> text.contains("Berater · 2,5 s · Daten: Kurse")), texts().toString());
        assertEquals("1 · Welche Werte laufen gemeinsam?", chosen());
        assertEquals(List.of("Tabelle „Korrelation“: Wert, Rang", "Text: Zwei laufen fast gleich."),
                onFx(() -> panel.presentable().items().stream().map(item -> item.text()).toList()));
    }

    @Test void theUserChangesAScriptAndRunsItAsTheirOwn() throws Exception {
        calculate("Der Berater rechnet", "first()", report(table("Alt")));
        await("the result", () -> texts().contains("Alt"));

        press("lab-script");
        assertEquals("first()", code());
        assertTrue(room.warm, "whoever opens a script is about to run one");
        type("# Mit meinen Werten\nsecond()");
        press("lab-run");
        await("the script to start", () -> room.ran.size() == 2);
        assertTrue(texts().contains("Alt"), "the result on the page stays until the next one is there");
        assertTrue(onFx(() -> node("lab-stop").getParent().isVisible()));
        room.answers.add(report(table("Neu")));
        await("the new result", () -> texts().contains("Neu"));
        assertEquals("2 · Mit meinen Werten", chosen());
        assertEquals("", calculations.find(2).orElseThrow().by());
        assertEquals("# Mit meinen Werten\nsecond()", code());
    }

    /** The summary of a regression is as wide as 80 letters; broken into lines nobody finds a figure's name again. */
    @Test void textInColumnsKeepsItsLines() throws Exception {
        String figures = "=".repeat(78) + "\n" + "Dep. Variable:           Demo Bank AG   R-squared:                       0.041\n".repeat(3);
        calculate("Zusammenhang", "fit()", report(new PythonReport.Text(figures), new PythonReport.Text("Ein Satz, der länger ist als das Fenster breit. ".repeat(6))));
        await("the result", () -> texts().stream().anyMatch(text -> text.startsWith("Ein Satz")));
        for (int wide : new int[] {1000, 460, 300}) {
            onFx(() -> {
                stage.setWidth(wide);
                return null;
            });
            // Asked where the window is laid out: another thread sees a page that is only half there.
            await("the letters to follow the width " + wide, () -> onFx(() -> {
                Label columns = label("Dep. Variable"), words = label("Ein Satz");
                double line = new javafx.scene.text.Text("X").getLayoutBounds().getHeight();
                return columns.getHeight() < 5 * (columns.getFont().getSize() * 1.6 + 2) && !columns.isWrapText() && words.isWrapText()
                        && words.getHeight() > line && (wide > 500 ? columns.getFont().getSize() == 12 : columns.getFont().getSize() < 12)
                        && columns.getParent().getParent().getBoundsInParent().getHeight() >= columns.getHeight();
            }));
        }
    }

    private Label label(String start) {
        return panel.node().lookupAll(".lab-text").stream().map(Label.class::cast).filter(one -> one.getText().contains(start)).findFirst().orElseThrow();
    }

    @Test void theSameScriptRunsAgainInItsPlace() throws Exception {
        calculate("Kurse von heute", "prices()", report(table("Gestern")));
        await("the result", () -> texts().contains("Gestern"));
        press("lab-run");
        room.answers.add(report(table("Heute")));
        await("the new result", () -> texts().contains("Heute"));
        assertEquals(List.of(1), calculations.list().stream().map(Calculation::number).toList());
        assertEquals("Berater", calculations.list().get(0).by());

        onFx(() -> {
            panel.refresh();
            return null;
        });
        room.answers.add(report(table("Morgen")));
        await("the arrow in the window's frame does the same", () -> texts().contains("Morgen"));
    }

    @Test void whatTheUserWritesStaysWhenAnAdvisorFinishes() throws Exception {
        press("lab-add");
        assertEquals("Noch nicht gerechnet", empty());
        assertTrue(onFx(() -> node("lab-run").isDisabled()), "nothing written yet");
        type("mine = 1");
        assertFalse(onFx(() -> node("lab-run").isDisabled()));

        calculate("Der Berater rechnet", "theirs()", report(table("Fremd")));
        await("the list to know it", () -> onFx(() -> results().getItems().size()) == 1);
        assertEquals("mine = 1", code());
        assertEquals("Noch nicht gerechnet", empty());

        press("lab-run");
        room.answers.add(report(table("Meins")));
        await("the own result", () -> texts().contains("Meins"));
        assertEquals("2 · Eigenes Skript", chosen());
    }

    @Test void aScriptThatRunsCanBeStopped() throws Exception {
        press("lab-add");
        type("while True: pass");
        press("lab-run");
        await("the button to stop it", () -> button("Anhalten") != null);
        onFx(() -> {
            button("Anhalten").fire();
            return null;
        });
        await("the end", () -> texts().contains("Angehalten."));
        assertFalse(calculations.running().isPresent());
    }

    @Test void aMistakeNamesItsLineAndKeepsWhatCameBefore() throws Exception {
        calculate("Mit Fehler", "p['Schluss']", new PythonReport(PythonReport.End.ERROR, "KeyError: 'Schluss'", List.of("Zeile 4: p['Schluss']"),
                List.of(new PythonReport.Text("Bis hierher.")), List.of(), List.of(), 0.1, false));
        await("the mistake", () -> texts().contains("KeyError: 'Schluss'"));
        assertTrue(texts().containsAll(List.of("Zeile 4: p['Schluss']", "Bis hierher.")), texts().toString());
    }

    @Test void aResultIsDeletedAfterAQuestion() throws Exception {
        calculate("Erste", "one()", report(table("Eins")));
        calculate("Zweite", "two()", report(table("Zwei")));
        await("the results", () -> texts().contains("Zwei"));
        Platform.runLater(() -> panel.options().get(0).fire());
        await("the question", () -> onFx(() -> question()).isPresent());
        onFx(() -> {
            ((Button) question().orElseThrow().lookupButton(ButtonType.OK)).fire();
            return null;
        });
        await("the one before", () -> texts().contains("Eins"));
        assertEquals("1 · Erste", chosen());
        assertEquals(1, calculations.list().size());
    }

    @Test void aNarrowWindowScrollsOnlyDownwards() throws Exception {
        calculate("Breit", "wide()", report(new PythonReport.Picture("Kurse", "", png(1800, 1000)), wide(), new PythonReport.Picture("Kurse", "", png(1800, 1000))));
        await("the result", () -> onFx(() -> panel.node().lookupAll(".lab-picture").size()) == 2);
        for (double size : new double[]{1200, 700, 320, 700}) {
            onFx(() -> {
                stage.setWidth(size);
                return null;
            });
            Thread.sleep(150);
            onFx(() -> {
                Node page = panel.node().lookup(".lab-scroll");
                page.getScene().getRoot().applyCss();
                page.getScene().getRoot().layout();
                double inside = page.lookup(".viewport").getLayoutBounds().getWidth();
                assertEquals(inside, page.lookup(".lab-page").getLayoutBounds().getWidth(), 0.5, "at " + size);
                for (Node picture : page.lookupAll(".lab-picture")) {
                    assertTrue(((ImageView) picture).getLayoutBounds().getWidth() <= inside, "the chart fits at " + size);
                }
                for (Node bar : page.lookupAll(".scroll-bar")) {
                    if (bar.getParent() == page) assertTrue(((ScrollBar) bar).getOrientation() == Orientation.VERTICAL || !bar.isVisible(), "no bar at the bottom at " + size);
                }
                assertEquals((int) inside - (int) (page.lookup(".lab-page").getLayoutBounds().getWidth() - inside), width.get(), 26, "charts are drawn for this width");
                return null;
            });
        }
    }

    @Test void withoutABrowserTheWindowSaysWhatIsMissing() throws Exception {
        room.obstacle = "Dafür fehlt der Browser Edge.";
        onFx(() -> {
            panel.close();
            panel = new LabPanel(calculations, width::set);
            stage.getScene().setRoot(new BorderPane(panel.node()));
            return null;
        });
        await("the window", () -> empty() != null);
        assertEquals("Dafür fehlt der Browser Edge.", empty());
        assertNull(button("Berater fragen"), "an advisor could not calculate either");
    }

    // ── The room and what it brings out ────────────────────────

    /** Runs no Python: a script ends when the test hands in what it brought out. */
    private static final class Room implements PythonRoom {
        final List<PythonScript> ran = new CopyOnWriteArrayList<>();
        final BlockingQueue<PythonReport> answers = new LinkedBlockingQueue<>();
        volatile String obstacle;
        volatile boolean warm;

        @Override public void warmUp() {
            warm = true;
        }

        @Override public PythonReport run(PythonScript script) {
            ran.add(script);
            try {
                PythonReport report = answers.poll(20, TimeUnit.SECONDS);
                return report == null ? PythonReport.broken("Der Test hat nichts geliefert.") : report;
            } catch (InterruptedException ended) {
                return PythonReport.broken("Abgebrochen.");
            }
        }

        @Override public void stop() {
            answers.add(new PythonReport(PythonReport.End.STOPPED, "", List.of(), List.of(), List.of(), List.of(), 1, false));
        }

        @Override public Optional<String> obstacle() {
            return Optional.ofNullable(obstacle);
        }

        @Override public void close() {
        }
    }

    private static final class Memory implements CalculationStore {
        @Override public List<Calculation> load() {
            return List.of();
        }

        @Override public void save(Calculation calculation) {
        }

        @Override public void delete(int number) {
        }
    }

    private Thread advisor(String title, String code) {
        return Thread.ofVirtual().start(() -> calculations.run(title, code, "Berater"));
    }

    private void calculate(String title, String code, PythonReport report) throws Exception {
        room.answers.add(report);
        advisor(title, code).join();
    }

    private static PythonReport report(PythonReport.Part... parts) {
        return new PythonReport(PythonReport.End.OK, "", List.of(), List.of(parts), List.of(), List.of("Kurse"), 2.5, false);
    }

    private static PythonReport.Table table(String title) {
        return new PythonReport.Table(title, List.of(new PythonReport.Column("Wert", PythonReport.Kind.TEXT, 0),
                new PythonReport.Column("Rang", PythonReport.Kind.NUMBER, 0)), List.of(Arrays.asList("SAP", 1L), Arrays.asList("Allianz", 2L)), 1, 0, 0);
    }

    private static PythonReport.Table wide() {
        List<PythonReport.Column> columns = new ArrayList<>();
        List<Object> row = new ArrayList<>();
        for (int at = 0; at < 30; at++) {
            columns.add(new PythonReport.Column("Spalte " + at, PythonReport.Kind.NUMBER, 2));
            row.add(at * 1000.5);
        }
        return new PythonReport.Table("Breit", columns, List.of(row, row), 0, 0, 0);
    }

    private static byte[] png(int width, int height) throws Exception {
        ByteArrayOutputStream png = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", png);
        return png.toByteArray();
    }

    // ── What stands in the window ──────────────────────────────

    private Node node(String id) {
        return panel.node().lookup("#" + id);
    }

    @SuppressWarnings("unchecked")
    private CompactComboBox<Calculation> results() {
        return (CompactComboBox<Calculation>) node("lab-results");
    }

    private String chosen() throws Exception {
        return onFx(() -> results().getValue().number() + " · " + results().getValue().title());
    }

    private String code() throws Exception {
        return onFx(() -> ((TextArea) node("lab-code")).getText());
    }

    private void type(String text) throws Exception {
        onFx(() -> {
            ((TextArea) node("lab-code")).setText(text);
            return null;
        });
    }

    private void press(String id) throws Exception {
        onFx(() -> {
            if (node(id) instanceof ToggleButton toggle) toggle.fire();
            else ((Button) node(id)).fire();
            return null;
        });
    }

    /** The sentence in the middle of a window without a result; null when there is one. */
    private String empty() throws Exception {
        return onFx(() -> panel.node().lookup(".empty-state") instanceof EmptyState state && state.isVisible() ? state.text() : null);
    }

    private Button button(String text) throws Exception {
        return onFx(() -> panel.node().lookupAll(".button").stream().filter(node -> node instanceof Button button && button.isVisible() && text.equals(button.getText()))
                .map(Button.class::cast).findFirst().orElse(null));
    }

    private List<String> texts() throws Exception {
        return onFx(() -> {
            Node page = panel.node().lookup(".lab-scroll");
            return page == null || !page.isVisible() ? List.of() : page.lookupAll(".label").stream().filter(Label.class::isInstance).map(node -> ((Label) node).getText()).toList();
        });
    }

    private static Optional<DialogPane> question() {
        return Window.getWindows().stream().filter(window -> window instanceof Stage dialog && "Auswertung löschen".equals(dialog.getTitle()))
                .map(window -> window.getScene().getRoot().lookup(".dialog-pane")).filter(DialogPane.class::isInstance).map(DialogPane.class::cast).findFirst();
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(15);
        while (!condition.call()) {
            if (System.nanoTime() > until) fail("Did not come: " + what);
            Thread.sleep(30);
        }
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        if (Platform.isFxApplicationThread()) return action.call();
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        try {
            return task.get(20, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }
}
