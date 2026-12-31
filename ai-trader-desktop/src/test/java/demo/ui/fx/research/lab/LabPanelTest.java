package demo.ui.fx.research.lab;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.advisors.Advisor;
import com.aresstack.aitrader.application.advisors.AdvisorAttachment;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.product.Holdings;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.application.python.Calculation;
import com.aresstack.aitrader.application.python.CalculationStore;
import com.aresstack.aitrader.application.python.Calculations;
import com.aresstack.aitrader.application.python.PythonLook;
import com.aresstack.aitrader.application.python.PythonReport;
import com.aresstack.aitrader.application.python.PythonRoom;
import com.aresstack.aitrader.application.python.PythonScript;
import com.aresstack.aitrader.application.python.ReadyQuestion;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.product.ProductLink;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.assistant.Suggestions;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.ui.CompactComboBox;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.image.ImageView;
import javafx.scene.input.ContextMenuEvent;
import javafx.scene.layout.BorderPane;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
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
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/** The window „Forschungslabor“ with a room in which the test says what a script brings out, and when. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LabPanelTest {
    private static final Instrument BANK = company("Bank"), INDUSTRY = company("Industrie");
    private static final Instrument WARRANT = new Instrument("W1", "Call Demo Industrie", "", "EUR", "DE000DEMOW15", "DEMOW1", BigDecimal.ONE, List.of(), "", "Optionsschein");

    @TempDir Path home;
    private final Room room = new Room();
    private final AtomicInteger width = new AtomicInteger();
    private final Calculations calculations = new Calculations(room, new Memory(), DemoLab.CLOCK, () -> PythonLook.DARK.withWidth(width.get()));
    private final Links links = new Links();
    private final Depot depot = new Depot();
    private final AskLab menu = new AskLab();
    private DemoLab lab;
    private FxWorkspace workspace;
    private LabPanel panel;
    private Stage stage;

    @BeforeAll static void startToolkit() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void open() throws Exception {
        lab = new DemoLab(home);
        lab.services.provide(ProductLinks.class, links);
        lab.services.provide(Holdings.class, depot);
        onFx(() -> {
            workspace = lab.workspace();
            panel = panel();
            stage = new Stage();
            Scene scene = new Scene(new BorderPane(panel.node()), 700, 500);
            // How high a line or a scroll bar is comes from the style sheets.
            ThemeManager.get().style(scene);
            stage.setScene(scene);
            stage.show();
            return null;
        });
        await("the kept results are read", this::asks);
    }

    private LabPanel panel() {
        return new LabPanel(calculations, width::set, new LabMarkets(lab.services), menu, lab.context, workspace);
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            panel.close();
            workspace.close();
            stage.close();
            return null;
        });
        calculations.close();
    }

    @Test void whatAnAdvisorCalculatesAppearsByItself() throws Exception {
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
        return panel.node().lookupAll(".lab-blocks .label").stream().map(Label.class::cast).filter(one -> one.getText().contains(start)).findFirst().orElseThrow();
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
        press("lab-own");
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
        press("lab-own");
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

    /** The advisor learns which result is meant, what it says and what was clicked in it. */
    @Test void aRightClickAsksTheAdvisorAboutAResult() throws Exception {
        calculate("Demo Bank AG: Wie tief fällt der Kurs, bevor er dreht?", "setbacks()", report(new PythonReport.Text("Nach 14 % ist üblicherweise Schluss."),
                table("Die letzten Rückgänge"), new PythonReport.Picture("Rückgänge von mindestens 12 %", "  Kurs: 90 Punkte, erster 12", png(900, 500))));
        await("the result", () -> texts().contains("Die letzten Rückgänge"));

        AdvisorAttachment whole = askedAbout(label("ist üblicherweise"));
        assertEquals("Auswertung", whole.kind());
        assertEquals("Demo Bank AG Wie tief fällt der Kurs…", whole.title(), "short enough for the input field");
        assertTrue(whole.details().startsWith("Auswertung 1 im Fenster Forschungslabor, ") && whole.details().contains("Nach 14 % ist üblicherweise Schluss.")
                && !whole.details().contains("Angeklickt"), whole.details());
        assertEquals("Einfach erklären", AdvisorComposer.get().questions().getFirst().label());
        assertEquals(whole, askedAbout(panel.node().lookup(".lab-origin")), "whatever has no menu of its own stands for the whole result");

        AdvisorAttachment table = askedAbout(panel.node().lookup(".lab-table")), chart = askedAbout(panel.node().lookup(".lab-picture"));
        assertEquals("Die letzten Rückgänge", table.title());
        assertTrue(table.details().contains("Angeklickt hat der Nutzer darin:\n[Tabelle „Die letzten Rückgänge“, "), table.details());
        assertEquals("Rückgänge von mindestens 12 %", chart.title());
        assertTrue(chart.details().contains("Nach 14 % ist") && chart.details().contains("[Diagramm „Rückgänge von mindestens 12 %“]\n  Kurs: 90 Punkte, erster 12"), chart.details());

        calculate("Mit Fehler", "x", new PythonReport(PythonReport.End.ERROR, "NameError: name 'x' is not defined", List.of("Zeile 1: x"), List.of(), List.of(), List.of(), 0.1, false));
        await("the mistake", () -> texts().contains("Zeile 1: x"));
        AdvisorAttachment failed = askedAbout(panel.node().lookup(".lab-problem"));
        assertTrue(failed.details().contains("Sie ist nicht fertig geworden: NameError: name 'x' is not defined\nZeile 1: x"), failed.details());
        assertEquals(List.of("Woran liegt es?"), AdvisorComposer.get().questions().stream().map(Suggestions.Suggestion::label).toList());
        onFx(() -> {
            AdvisorComposer.get().clear();
            return null;
        });
    }

    /** Opens the menu as the right mouse button does and takes its first entry. */
    private static AdvisorAttachment askedAbout(Node node) throws Exception {
        return onFx(() -> {
            AdvisorComposer.get().clear();
            Bounds place = node.localToScreen(node.getLayoutBounds());
            Event.fireEvent(node, new ContextMenuEvent(ContextMenuEvent.CONTEXT_MENU_REQUESTED, 4, 4, place.getMinX() + 4, place.getMinY() + 4, false, null));
            ContextMenu menu = Window.getWindows().stream().filter(ContextMenu.class::isInstance).map(ContextMenu.class::cast).findFirst().orElseThrow();
            MenuItem ask = menu.getItems().getFirst();
            assertEquals("Berater fragen", ask.getText());
            menu.hide();
            ask.fire();
            assertEquals(1, AdvisorComposer.get().attached().size());
            assertEquals(Advisor.RESEARCH, AdvisorComposer.get().asked().get(), "whoever calculates explains it");
            return AdvisorComposer.get().attached().getFirst();
        });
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
            panel = panel();
            stage.getScene().setRoot(new BorderPane(panel.node()));
            return null;
        });
        await("the window", () -> empty() != null);
        assertEquals("Dafür fehlt der Browser Edge.", empty());
        assertNull(button("Berater fragen"), "an advisor could not calculate either");
    }

    // ── The ready questions ────────────────────────────────────

    @Test void aClickAnswersAQuestionAboutTheShareTheUserLooksAt() throws Exception {
        assertEquals(List.of("Dafür muss erst ein Wertpapier gewählt sein."), reasons("setbacks", "moves", "earnings", "market"));
        assertTrue(onFx(() -> node("lab-subject-search").isVisible()), "the search waits for a name");
        look(BANK);
        await("the share in focus", () -> "Demo Bank AG".equals(subject()));
        assertEquals(List.of(""), reasons("setbacks", "moves", "earnings", "market"));

        press("lab-ask-setbacks");
        await("the question while it is calculated", () -> "Demo Bank AG: Wie tief fällt der Kurs, bevor er dreht?".equals(empty()));
        await("the script", () -> room.ran.size() == 1);
        assertTrue(room.ran.getFirst().code().contains("wert = \"" + BANK.isin() + "\"  # Demo Bank AG\n"), room.ran.getFirst().code());
        room.answers.add(report(table("Rückgänge")));
        await("the answer", () -> texts().contains("Rückgänge"));
        assertFalse(asks());
        assertEquals("1 · Demo Bank AG: Wie tief fällt der Kurs, bevor er dreht?", chosen());
        assertEquals("", calculations.list().getFirst().by());

        press("lab-add");
        assertTrue(asks());
        assertTrue(onFx(() -> node("lab-add").isDisabled()), "here they are already");
        assertNull(onFx(() -> results().getValue()));
        assertEquals(DateTimeFormatter.ofPattern("dd.MM. HH:mm").format(DemoLab.CLOCK.instant().atZone(ZoneId.systemDefault())), answered("setbacks"));
        assertEquals("", answered("moves"));
    }

    /** "Im Forschungslabor fragen" in the menu of a security, whether the window is open or opens for it. */
    @Test void whoeverComesWithASecurityFindsTheQuestionsAboutIt() throws Exception {
        look(BANK);
        calculate("Kurse von heute", "prices()", report(table("Heute")));
        await("the result", () -> texts().contains("Heute"));
        onFx(() -> {
            menu.ask(workspace, INDUSTRY);
            return null;
        });
        assertTrue(asks());
        assertEquals("Demo Industrie AG", subject());
        assertEquals(List.of(""), reasons("setbacks", "moves", "earnings", "market"));

        onFx(() -> {
            panel.close();
            menu.ask(workspace, WARRANT);
            panel = panel();
            stage.getScene().setRoot(new BorderPane(panel.node()));
            return null;
        });
        await("the kept results are read", () -> onFx(() -> results().getItems().size()) == 1);
        assertTrue(asks(), "a result from before does not push them away");
        assertEquals(WARRANT.name(), subject());
    }

    @Test void anAnswerFromBeforeIsThereAtOnceUntilTheNewOneComes() throws Exception {
        look(BANK);
        await("the share in focus", () -> "Demo Bank AG".equals(subject()));
        room.answers.add(report(table("Gestern")));
        press("lab-ask-volatility");
        await("the answer", () -> texts().contains("Gestern"));
        press("lab-add");
        press("lab-ask-volatility");
        await("what was found before", () -> texts().contains("Gestern"));
        await("the calculation", () -> room.ran.size() == 2);
        await("the progress above it", () -> onFx(() -> node("lab-stop").getParent().isVisible()));
        room.answers.add(report(table("Heute")));
        await("the new answer", () -> texts().contains("Heute"));
        assertEquals(1, calculations.list().size(), "looking every morning does not fill the list");
    }

    @Test void behindAWarrantTheShareItFollowsCounts() throws Exception {
        look(WARRANT);
        await("the warrant", () -> "Call Demo Industrie".equals(subject()));
        assertEquals(List.of("Der Basiswert wird noch gesucht."), reasons("setbacks", "earnings", "product"));
        links.found = true;
        links.listeners.forEach(listener -> listener.accept(links.find(WARRANT)));
        await("the share, and which warrant", () -> (INDUSTRY.name() + " · DEMOW1").equals(subject()));
        assertEquals(List.of(""), reasons("setbacks", "earnings", "product"));
        press("lab-ask-moves");
        await("the script", () -> room.ran.size() == 1);
        assertTrue(room.ran.getFirst().code().contains("\nwert = \"" + INDUSTRY.isin() + "\"  # " + INDUSTRY.name() + "\n"));
        room.answers.add(report(table("Weite")));
        await("the answer", () -> texts().contains("Weite"));
    }

    @Test void oneQuestionIsAboutTheWarrantItself() throws Exception {
        look(INDUSTRY);
        await("the share", () -> INDUSTRY.name().equals(subject()));
        assertEquals(List.of("Das gibt es nur für Optionsscheine, Knock-outs und Zertifikate."), reasons("product"));
        assertEquals(List.of(""), reasons("setbacks", "earnings", "market"));
        links.found = true;
        look(WARRANT);
        await("the warrant", () -> (INDUSTRY.name() + " · DEMOW1").equals(subject()));
        press("lab-ask-product");
        await("the script", () -> room.ran.size() == 1);
        assertTrue(room.ran.getFirst().code().contains("\nwert = \"DEMOW1\"  # " + INDUSTRY.name() + " · DEMOW1\n"), room.ran.getFirst().code());
        assertEquals("DE000BASF111", QuestionSubject.productKey(new Instrument("W2", "Call", "", "EUR", "DE000BASF111", "BASF11", BigDecimal.ONE, List.of(), "", "Optionsschein")), "an ISIN is surer than a number");
        room.answers.add(report(table("Ergebnis")));
        await("the answer", () -> texts().contains("Ergebnis"));
        assertEquals("1 · " + INDUSTRY.name() + " · DEMOW1: " + ReadyQuestion.PRODUCT.text(), chosen());
    }

    @Test void anIndexReportsNoFigures() throws Exception {
        look(new Instrument("I1", "Demo-Index 12", "", "EUR", "", "", BigDecimal.ONE, List.of(), "", "Index"));
        await("the index", () -> "Demo-Index 12".equals(subject()));
        assertEquals(List.of(""), reasons("setbacks", "moves", "slump", "volatility", "hours"));
        assertEquals(List.of("Das gibt es nur für Aktien."), reasons("earnings", "market"));
    }

    @Test void theNameIsTheLinkToTheSearch() throws Exception {
        look(BANK);
        await("the share in focus", () -> "Demo Bank AG".equals(subject()));
        onFx(() -> {
            node("lab-subject").fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.ENTER, false, false, false, false));
            return null;
        });
        assertNull(onFx(() -> node("lab-subject")), "the field stands in its place");
        onFx(() -> {
            ((TextField) node("lab-subject-search")).setText("Industrie");
            return null;
        });
        await("the hits", () -> onFx(() -> hits().stream().anyMatch(hit -> hit.contains("Demo Industrie"))));
        onFx(() -> {
            node("lab-subject-search").fireEvent(new javafx.scene.input.KeyEvent(javafx.scene.input.KeyEvent.KEY_PRESSED, "", "", javafx.scene.input.KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("the other share", () -> "Demo Industrie AG".equals(subject()));
        look(company("Auto"));
        await("whatever was chosen last counts", () -> company("Auto").name().equals(subject()));
    }

    @Test void theValuesOfTheDepotAreComparedEachWithEach() throws Exception {
        assertEquals(List.of("Dafür braucht es eine Watchlist mit mindestens drei Aktien."), reasons("together"));
        depot.hold(BANK, INDUSTRY, WARRANT, company("Auto"));
        links.found = true;
        await("the depot among the lists", () -> onFx(() -> lists().getItems()).equals(List.of("Mein Depot")));
        assertEquals(List.of(""), reasons("together"));
        press("lab-ask-together");
        await("the script", () -> room.ran.size() == 1);
        assertTrue(room.ran.getFirst().code().contains("liste = \"Mein Depot\"\n"), room.ran.getFirst().code());
        room.answers.add(report(table("Paare")));
        await("the answer", () -> texts().contains("Paare"));
        assertEquals("1 · Mein Depot: Laufen die Werte im Gleichschritt?", chosen());
    }

    @Test void whileSomethingIsCalculatedNothingElseCanBeAsked() throws Exception {
        look(BANK);
        await("the share in focus", () -> "Demo Bank AG".equals(subject()));
        Thread advisor = advisor("Was der Berater wissen will", "long()");
        await("the calculation", () -> "Was der Berater wissen will".equals(empty()));
        press("lab-add");
        assertTrue(asks());
        assertTrue(onFx(() -> node("lab-stop").getParent().isVisible()), "now the toolbar says it");
        assertEquals(List.of("Gerade wird etwas anderes gerechnet."), reasons("setbacks", "earnings", "together"));
        room.answers.add(report(table("Fremd")));
        advisor.join();
        await("the advisor's result", () -> texts().contains("Fremd"));
    }

    @Test void aScriptThatIsClosedWithoutAResultLeadsBackToTheQuestions() throws Exception {
        press("lab-own");
        assertFalse(asks());
        press("lab-script");
        assertTrue(asks());
        press("lab-script");
        assertEquals("Noch nicht gerechnet", empty());
    }

    /** Someone who wrote half a script and looks something up in between goes on where they stopped. */
    @Test void aScriptThatWasBegunComesBackUntilItHasRun() throws Exception {
        look(BANK);
        await("the share in focus", () -> "Demo Bank AG".equals(subject()));
        press("lab-own");
        type("mine = 1");
        press("lab-script");
        assertTrue(asks());
        press("lab-ask-moves");
        room.answers.add(report(table("Weite")));
        await("the answer", () -> texts().contains("Weite"));
        press("lab-script");
        assertEquals(calculations.list().getFirst().code(), code(), "behind an answer stands its own script");
        press("lab-script");

        press("lab-add");
        press("lab-own");
        assertEquals("mine = 1", code());
        press("lab-run");
        room.answers.add(report(table("Meins")));
        await("the own result", () -> texts().contains("Meins"));
        assertEquals("mine = 1", room.ran.getLast().code());
        press("lab-add");
        press("lab-own");
        assertEquals("", code(), "what has run is kept with its result");
    }

    @Test void theListSaysWhatItIsForWhileNothingIsChosen() throws Exception {
        assertEquals("Auswertung", onFx(() -> results().getButtonCell().getText()));
        assertTrue(onFx(() -> results().isDisabled()));
        calculate("Der Berater rechnet", "theirs()", report(table("Fremd")));
        await("the result", () -> texts().contains("Fremd"));
        assertEquals("1 · Der Berater rechnet", onFx(() -> results().getButtonCell().getText()));
        press("lab-add");
        assertEquals("Auswertung", onFx(() -> results().getButtonCell().getText()));
        assertFalse(onFx(() -> results().isDisabled()));
    }

    /** With a long question in a narrow window its lines follow each other, and nothing sticks out at the side. */
    @Test void theQuestionsFitANarrowWindow() throws Exception {
        look(BANK);
        await("the share in focus", () -> "Demo Bank AG".equals(subject()));
        for (double size : new double[] {900, 320, 500}) {
            onFx(() -> {
                stage.setWidth(size);
                return null;
            });
            await("the rows to follow the width " + size, () -> onFx(() -> {
                Node view = panel.node().lookup(".lab-questions").getParent();
                double inside = view.getLayoutBounds().getWidth();
                return inside <= size && java.util.Arrays.stream(ReadyQuestion.values()).map(question -> (Button) node("lab-ask-" + question.id())).allMatch(row -> {
                    javafx.geometry.Bounds at = view.sceneToLocal(row.localToScene(row.getBoundsInLocal()));
                    javafx.scene.text.Text text = (javafx.scene.text.Text) row.lookup(".text");
                    return at.getMinX() >= 0 && at.getMaxX() <= inside && text.getText().equals(row.getText()) && row.getHeight() >= text.getLayoutBounds().getHeight();
                });
            }));
        }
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

    /** Knows which share the warrant follows once a test says so. */
    private static final class Links implements ProductLinks {
        final List<Consumer<ProductLink>> listeners = new CopyOnWriteArrayList<>();
        volatile boolean found;

        @Override public ProductLink find(Instrument asked) {
            if (!InstrumentRef.of(asked).sameInstrument(InstrumentRef.of(WARRANT))) return ProductLink.itself(asked);
            return found ? ProductLink.searching(WARRANT).to(INDUSTRY, Optional.empty()) : ProductLink.searching(WARRANT);
        }

        @Override public List<ProductLink> on(Instrument underlying) {
            return List.of();
        }

        @Override public Subscription onChange(Consumer<ProductLink> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }

        @Override public void learn(Instrument product, Instrument underlying, DerivativeTerms terms) {
        }

        @Override public void choose(Instrument product, Instrument underlying) {
        }
    }

    private static final class Depot implements Holdings {
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        private volatile List<Held> held = List.of();

        void hold(Instrument... values) {
            held = Arrays.stream(values).map(value -> new Held(InstrumentRef.of(value), null)).toList();
            listeners.forEach(Runnable::run);
        }

        @Override public List<Held> all() {
            return held;
        }

        @Override public Optional<String> account() {
            return Optional.of("Demo");
        }

        @Override public Subscription onChange(Runnable listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }

    private static Instrument company(String name) {
        return DemoCompanies.all().stream().map(company -> company.instrument()).filter(one -> one.name().contains(name)).findFirst().orElseThrow();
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

    // ── What the user does in the other windows ────────────────

    private void look(Instrument instrument) throws Exception {
        workspace.execute(WorkspaceCommand.SelectInstrument.of(null, instrument)).get(60, TimeUnit.SECONDS);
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
        return onFx(() -> panel.node().lookupAll(".button").stream().filter(node -> node instanceof Button button && shown(button) && text.equals(button.getText()))
                .map(Button.class::cast).findFirst().orElse(null));
    }

    private static boolean shown(Node node) {
        for (Node step = node; step != null; step = step.getParent()) if (!step.isVisible()) return false;
        return true;
    }

    /** Whether the window shows the questions. */
    private boolean asks() throws Exception {
        return onFx(() -> shown(panel.node().lookup(".lab-questions")));
    }

    /** The name the questions are about; null while the search stands there. */
    private String subject() throws Exception {
        return onFx(() -> node("lab-subject") instanceof Label name ? name.getText() : null);
    }

    private static List<String> hits() {
        return Window.getWindows().stream().filter(window -> window instanceof javafx.stage.Popup && window.isShowing())
                .flatMap(window -> window.getScene().getRoot().lookupAll(".label").stream()).map(label -> ((Label) label).getText()).toList();
    }

    @SuppressWarnings("unchecked")
    private CompactComboBox<String> lists() {
        return (CompactComboBox<String>) node("lab-lists");
    }

    /** Why these questions cannot be asked, every reason once; one empty text when all can. */
    private List<String> reasons(String... questions) throws Exception {
        return onFx(() -> Arrays.stream(questions).map(question -> {
            Button button = (Button) node("lab-ask-" + question);
            String tip = ((QuestionPage.Row) button.getParent()).tip();
            String explanation = ReadyQuestion.find(question).orElseThrow().explanation();
            assertTrue(tip.endsWith(explanation), tip);
            String why = tip.substring(0, tip.length() - explanation.length()).strip();
            assertEquals(!why.isEmpty(), button.isDisabled(), question);
            return why;
        }).distinct().toList());
    }

    /** When a question was answered last, as it stands beside it. */
    private String answered(String question) throws Exception {
        return onFx(() -> ((Label) node("lab-ask-" + question).getParent().lookup(".lab-time")).getText());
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
        long until = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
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
            return task.get(60, TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            throw failure;
        }
    }
}
