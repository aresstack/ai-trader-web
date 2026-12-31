package demo.ui.fx.research.school;

import com.aresstack.aitrader.analysis.drawing.ChartPoint;
import com.aresstack.aitrader.analysis.drawing.Drawing;
import com.aresstack.aitrader.analysis.drawing.DrawingStyle;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.Goal;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.Lesson;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.assistant.AdvisorComposer;
import demo.ui.fx.chart.DrawingLayer;
import demo.ui.fx.practice.PracticeDesk;
import demo.ui.fx.present.Narrator;
import demo.ui.fx.present.Spotlight;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.shell.PerspectiveHost;
import demo.ui.fx.shell.PerspectiveView;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Control;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Popup;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.*;

/** Lessons given in the whole program in demo mode, steered with their bar and card as a user does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LessonInProgramTest {
    @TempDir static Path home;
    private static DemoDesk desk;
    /** Sentences with these words stand until the test lets them go; all others are read in no time. */
    private static final Set<String> HELD = ConcurrentHashMap.newKeySet();

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.open(home);
        player().reading(text -> {
            long since = System.currentTimeMillis();
            return new Narrator.Saying() {
                @Override public boolean over() {
                    return System.currentTimeMillis() - since > 100 && HELD.stream().noneMatch(text::contains);
                }

                @Override public void stop() {
                }
            };
        });
        player().setAloud(false);
    }

    @AfterEach void endLesson() throws Exception {
        HELD.clear();
        player().running().ifPresent(LessonRun::end);
        await("the lesson is over", () -> player().running().isEmpty());
        onFx(() -> {
            AdvisorComposer.get().attached().clear();
            return null;
        });
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    private static void await(String what, Callable<Boolean> condition) throws Exception {
        // Opening a window takes long where several programs are tested at once.
        long deadline = System.currentTimeMillis() + 60_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) {
                desk.shot("lesson-stuck.png");
                throw new AssertionError("not in time: " + what + "; the lesson: " + player().running().map(LessonRun::describe).orElse("is over"));
            }
            Thread.sleep(40);
        }
    }

    // ── The program as the user has it before them ─────────────

    private static School school() {
        return (School) SchoolHelp.desk().orElseThrow();
    }

    private static LessonPlayer player() {
        return (LessonPlayer) school().player().get();
    }

    private static LessonRun.Status status() {
        return player().running().map(LessonRun::status).orElseThrow();
    }

    private static Node node(String id) throws Exception {
        return onFx(() -> desk.stage().getScene().getRoot().lookup("#" + id));
    }

    private static void press(String id) throws Exception {
        await(id + " is there", () -> node(id) != null);
        onFx(() -> {
            ((ButtonBase) desk.stage().getScene().getRoot().lookup("#" + id)).fire();
            return null;
        });
    }

    /** What the card says; empty while there is none. */
    private static String card() throws Exception {
        List<String> text = onCard(".step-text", node -> ((Label) node).getText());
        return text.isEmpty() ? "" : text.get(0);
    }

    /** Something of everything on the card with this style class. Looked up in the card: over the whole window it takes minutes. */
    private static <T> List<T> onCard(String styleClass, Function<Node, T> what) throws Exception {
        return onFx(() -> {
            Node card = desk.stage().getScene().getRoot().lookup("#step-card");
            return card == null ? List.of() : card.lookupAll(styleClass).stream().map(what).toList();
        });
    }

    private static void answer(String choice) throws Exception {
        List<ButtonBase> answers = onCard(".answer", ButtonBase.class::cast);
        onFx(() -> {
            answers.stream().filter(answer -> choice.equals(answer.getAccessibleText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** Whether it is the user's turn and the lesson watches what they do. */
    private static boolean looking() {
        LessonRun.Turn turn = player().running().map(LessonRun::turn).orElse(null);
        return turn != null && turn.part.watch() != null && turn.part.watch().looking();
    }

    private static List<String> perspectives() {
        return Stagehand.get().perspectives();
    }

    private static HistoricalChartView chart() {
        return Stagehand.get().window("chart").flatMap(Stagehand.get()::chart).orElseThrow();
    }

    /** What the lesson has drawn into the chart in front; nothing while its window is still opening. */
    private static List<Drawing> pointedOut() throws Exception {
        return onFx(() -> Stagehand.get().window("chart").flatMap(Stagehand.get()::chart)
                .map(chart -> chart.drawings().drawings().stream().filter(DrawingLayer::passing).toList()).orElse(List.of()));
    }

    private static String active() throws Exception {
        return onFx(() -> player().perspectives().activeId());
    }

    private static void execute(WorkspaceCommand command) throws Exception {
        assertTrue(onFx(() -> player().perspectives().execute(command)).get().ok());
    }

    private static void go(String perspective) throws Exception {
        execute(new WorkspaceCommand.ActivatePerspective(perspective));
    }

    // ── What is given ──────────────────────────────────────────

    private static Lesson lesson(LessonStep... steps) {
        return new Lesson("programm/probe", "Eine Probe", 3, "handel", List.of(), "Es geht los.", List.of(steps), "Das war es.",
                List.of("programm/erste-schritte"), List.of(), List.of(), LocalDate.of(2026, 12, 30));
    }

    private static LessonStep say(String text, Act... acts) {
        return new LessonStep.Say(text, List.of(acts), "");
    }

    private static LessonStep task(String text, Goal goal) {
        return new LessonStep.Task(text, goal, "So geht es.", List.of());
    }

    private static void start(LessonStep... steps) throws Exception {
        Lesson lesson = lesson(steps);
        onFx(() -> {
            player().lesson(lesson);
            return null;
        });
        await("the lesson runs", () -> player().running().isPresent());
    }

    // ── Tests ──────────────────────────────────────────────────

    @Test void aLessonFromItsOpeningToTheEnd() throws Exception {
        Stagehand hands = Stagehand.get();
        String mine = hands.open("chart", "Demo Bank AG");
        List<String> before = perspectives();
        HELD.add("Jede Kerze");
        start(say("Jede Kerze steht für einen Zeitraum, die letzte entsteht gerade.", new Act.Open("chart", Act.Example.SHARE),
                        new Act.Draw("chart", Act.Figure.LAST_CANDLE, "jetzt")),
                task("Jetzt du: Klick in der Watchlist auf irgendeinen Wert.", new Goal.Selected("watchlist", "", "")),
                new LessonStep.Question("Wo schaust du nach?", List.of("Hier", "Dort", "Nirgends"), 0,
                        List.of("Genau. Hier steht es.", "Dort steht nichts.", "Das hilft dir nicht.")));

        await("the candle is explained", () -> card().startsWith("Jede Kerze"));
        assertTrue(perspectives().contains("Trading-Schule"));
        assertFalse(hands.isOpen(mine), "the user's windows are elsewhere");
        await("it is drawn", () -> !pointedOut().isEmpty());
        desk.shot("lesson-draw.png");
        HELD.clear();

        await("it is the user's turn", () -> card().startsWith("Jetzt du") && looking());
        assertEquals(2, status().step());
        press("lesson-help");
        await("the hint is there", () -> onCard(".article-note", note -> ((Label) note).getText()).contains("So geht es."));
        // One more frame, then the card has the room for it.
        Thread.sleep(150);
        desk.shot("lesson-task.png");
        hands.select("watchlist", "2", "");
        await("the question is asked", () -> onCard(".answer", node -> node).size() == 3);
        desk.shot("lesson-question.png");
        HELD.add("Dort steht nichts");
        answer("Dort");
        await("the reasons are on the card", () -> onCard(".because", note -> ((Label) note).getText()).contains("Dort steht nichts."));
        desk.shot("lesson-answer.png");
        HELD.clear();

        await("the sentence to remember", () -> card().startsWith("Zum Merken"));
        await("the next lesson is offered", () -> node("lesson-next") != null);
        desk.shot("lesson-end.png");
        press("lesson-done");
        await("the lesson is over", () -> player().running().isEmpty());

        assertEquals(before, perspectives());
        assertTrue(hands.isOpen(mine), "back where the user was");
        assertTrue(pointedOut().isEmpty(), "nothing of it stays in the user's own charts");
        await("the bar is gone", () -> onFx(() -> !player().bar().isVisible()));
        assertEquals("", card());
        desk.shot("lesson-after.png");
        hands.close(mine);
    }

    /** Where there is nothing else to look at the advisor stands large in the middle; beside a window the card is a small note again. */
    @Test void theAdvisorHasTheEmptyDeskForThemselves() throws Exception {
        HELD.addAll(List.of("Es geht los", "Erst ein Gedanke", "Hier stellst du", "Darüber noch"));
        start(say("Erst ein Gedanke."),
                say("Hier stellst du den Zeitraum ein.", new Act.Open("chart", Act.Example.SHARE), new Act.Point("chart", "Chart-Einstellungen", "")),
                say("Darüber noch ein Wort."));
        await("the advisor stands on the desk", () -> board() != null && onCard(".step-title", node -> ((Label) node).getText()).equals(List.of("Eine Probe")));
        Thread.sleep(400);
        desk.shot("lesson-board.png");
        Bounds middle = onFx(() -> {
            Node area = desk.stage().getScene().getRoot().lookupAll(".workspace-area").stream().filter(LessonInProgramTest::seen).findFirst().orElseThrow();
            return area.localToScene(area.getLayoutBounds());
        });
        Bounds advisor = onFx(() -> board().localToScene(board().getLayoutBounds())), words = onFx(LessonInProgramTest::words);
        assertTrue(advisor.getWidth() > 200, "large: " + advisor);
        assertTrue(advisor.getMaxX() < words.getMinX(), "the words beside the advisor");
        assertEquals(middle.getCenterY(), advisor.getCenterY(), 2);
        assertEquals(middle.getCenterY(), words.getCenterY(), 2);
        assertEquals(middle.getCenterX(), (advisor.getMinX() + words.getMaxX()) / 2, 2);

        HELD.remove("Es geht los");
        await("the first thought", () -> card().startsWith("Erst"));
        assertEquals(advisor, onFx(() -> board().localToScene(board().getLayoutBounds())), "the advisor does not move about");
        assertEquals(List.of(), onCard(".step-title", node -> node));

        HELD.remove("Erst ein Gedanke");
        await("the place in the chart is framed", () -> card().startsWith("Hier") && onFx(() -> Spotlight.get().bounds() != null));
        await("the card is a note beside it", () -> board() == null && onFx(() -> words().getWidth() == 320));
        Thread.sleep(300);
        Bounds beside = onFx(LessonInProgramTest::words);

        HELD.remove("Hier stellst du");
        await("the next thought", () -> card().startsWith("Darüber"));
        await("the frame went with its step", () -> onFx(() -> Spotlight.get().target() == null));
        Thread.sleep(300);
        assertEquals(beside.getMinX(), onFx(() -> words().getMinX()), 1, "the card stays where the eyes are");
        assertEquals(beside.getMinY(), onFx(() -> words().getMinY()), 1);
    }

    /**
     * What a lesson does not set is nobody's concern: no closed window is built only to look how it is set, which took seconds
     * at the beginning and at the end. And no frame of one step stays while the next one still opens its window.
     */
    @Test void aLessonLeavesAloneWhatItDoesNotSet() throws Exception {
        HELD.addAll(List.of("Hier stellst du", "Und das ist"));
        start(say("Hier stellst du den Zeitraum ein.", new Act.Open("chart", Act.Example.SHARE), new Act.Put("chart", "Zeitraum", "5 Tage"), new Act.Point("chart", "Zeitraum", "")),
                say("Und das ist der Newsroom.", new Act.Open("news", null), new Act.Point("news", "Aktualisieren", "")),
                say("Mehr nicht."));
        await("the place in the chart is framed", () -> card().startsWith("Hier") && onFx(() -> Spotlight.get().bounds() != null));
        assertEquals(List.of(), onFx(LessonInProgramTest::builtForNothing));
        Node framed = onFx(() -> Spotlight.get().target());

        HELD.remove("Hier stellst du");
        await("the frame goes before the next window is there", () -> onFx(() -> Spotlight.get().target() == null));
        await("the next place is framed", () -> card().startsWith("Und") && onFx(() -> Spotlight.get().bounds() != null));
        assertNotSame(framed, onFx(() -> Spotlight.get().target()));
    }

    /** The windows that exist although nobody has ever seen them; on the JavaFX thread. */
    private static List<String> builtForNothing() {
        PerspectiveView shown = ((PerspectiveHost) desk.stage().getScene().getRoot().lookup(".perspective-host")).active();
        WorkspaceState state = player().perspectives().active().state();
        return state.panels().stream().filter(panel -> !state.inCenter(panel.panelId()) && !state.tools().isOpen(panel.panelId())
                && shown.registry().existing(panel.panelId()).isPresent()).map(panel -> panel.kind().label()).toList();
    }

    /** The advisor on the empty desk, or null. */
    private static Node board() throws Exception {
        return onFx(() -> desk.stage().getScene().getRoot().getChildrenUnmodifiable().stream().filter(ImageView.class::isInstance).findFirst().orElse(null));
    }

    private static boolean seen(Node node) {
        for (Node at = node; at != null; at = at.getParent()) if (!at.isVisible()) return false;
        return true;
    }

    /** Where the words stand; on the JavaFX thread. */
    private static Bounds words() {
        Node card = desk.stage().getScene().getRoot().lookup("#step-card");
        return card.localToScene(card.getLayoutBounds());
    }

    @Test void whatTheAdvisorSearchesIsThereForItsStep() throws Exception {
        HELD.addAll(List.of("Hier oben", "Und mit", "Danach"));
        start(say("Hier oben tippst du den Namen.", new Act.Search(Act.Example.SHARE, Act.By.NAME, "")),
                say("Und mit der Nummer.", new Act.Search(Act.Example.US_SHARE, Act.By.WKN, "")), say("Danach etwas anderes."), say("Und zum Schluss."));
        await("the hits are there", () -> hits().contains("Demo Industrie AG"));
        assertEquals("Demo Ind", searched());
        await("the words stand beside them", () -> onFx(() -> Spotlight.get().target() != null && !words().intersects(hitList())));
        desk.shot("lesson-search.png");
        HELD.remove("Hier oben");
        await("the next hits are there", () -> hits().contains("Demo US Corp") && !hits().contains("Demo Industrie AG"));
        assertEquals("DEMOU1", searched());
        HELD.remove("Und mit");
        await("something else is said", () -> card().startsWith("Danach"));
        await("the search is as it was", () -> searched().isEmpty() && hits().isEmpty());
        // What the user writes meanwhile stays theirs.
        onFx(() -> {
            ((TextField) desk.stage().getScene().getRoot().lookup("#global-search")).setText("Bank");
            return null;
        });
        HELD.clear();
        await("the end", () -> card().startsWith("Zum Merken"));
        press("lesson-done");
        await("the lesson is over", () -> player().running().isEmpty());
        assertEquals("Bank", searched());
        onFx(() -> {
            ((TextField) desk.stage().getScene().getRoot().lookup("#global-search")).clear();
            return null;
        });
    }

    /** What stands in the search at the top. */
    private static String searched() throws Exception {
        return ((TextField) node("global-search")).getText();
    }

    /** What the open list of hits says; empty while there is none. */
    private static String hits() throws Exception {
        return onFx(() -> Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing())
                .map(popup -> popup.getScene().getRoot().lookup(".search-popup .list-view")).filter(ListView.class::isInstance)
                .map(list -> ((ListView<?>) list).getItems().toString()).findFirst().orElse(""));
    }

    /** Where the list of hits lies in the main window; on the JavaFX thread. */
    private static Bounds hitList() {
        Node list = Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing())
                .map(popup -> popup.getScene().getRoot().lookup(".search-popup")).filter(java.util.Objects::nonNull).findFirst().orElseThrow();
        return desk.stage().getScene().getRoot().screenToLocal(list.localToScreen(list.getLayoutBounds()));
    }

    @Test void helpWithATaskComesBitByBit() throws Exception {
        start(say("Das ist der Chart.", new Act.Open("chart", Act.Example.SHARE)), task("Stell den Chart auf fünf Tage.", new Goal.Setting("chart", "Zeitraum", "5 Tage")));
        await("it is the user's turn", () -> looking());
        LessonRun run = player().running().orElseThrow();
        press("lesson-help");
        await("the hint", () -> run.turn().help() == LessonRun.Help.HINT);
        assertNull(onFx(() -> Spotlight.get().target()), "words come first");
        await("more help is offered", () -> onCard(".button", node -> ((ButtonBase) node).getText()).contains("Wo ist das?"));
        press("lesson-help");
        await("the place is framed", () -> onFx(() -> Spotlight.get().target() != null));
        await("the last help is offered", () -> onCard(".button", node -> ((ButtonBase) node).getText()).contains("Zeig es mir"));
        desk.shot("lesson-framed.png");
        press("lesson-help");
        await("the advisor has done it", () -> card().startsWith("Zum Merken"));
        assertEquals("5 Tage", Stagehand.get().value("chart", "Zeitraum").orElse(""));
    }

    @Test void whatTheUserDoesIsNoticed() throws Exception {
        start(say("Das ist der Chart.", new Act.Open("chart", Act.Example.SHARE)),
                task("Öffne die Marktübersicht.", new Goal.Opened("indices")),
                task("Blende den RSI ein.", new Goal.IndicatorShown("rsi")),
                task("Zeichne eine Linie.", new Goal.Drawn("")),
                task("Nimm einen Wert in die Watchlist auf.", new Goal.Watched()),
                task("Such nach einem Wort.", new Goal.Setting("chart", "Intervall", "")));
        await("the window is asked for", () -> status().step() == 2 && looking());
        Stagehand.get().open("indices", null);
        await("the indicator is asked for", () -> status().step() == 3 && looking());
        onFx(() -> {
            chart().showIndicator(new IndicatorSpec(IndicatorType.RSI, Map.of()));
            return null;
        });
        await("the drawing is asked for", () -> status().step() == 4 && looking());
        onFx(() -> {
            var candles = chart().chart().visibleCandles();
            chart().drawings().add(Drawing.create("horizontal-line", List.of(new ChartPoint(candles.get(0).time(), candles.get(0).close().doubleValue())), DrawingStyle.DEFAULT));
            return null;
        });
        await("the watchlist is asked for", () -> status().step() == 5 && looking());
        var lists = school().context().watchlists();
        var list = onFx(() -> lists.all().get(0));
        var taken = list.entries().get(list.entries().size() - 1);
        onFx(() -> {
            lists.remove(list.id(), taken.listing().id());
            return null;
        });
        Thread.sleep(700);
        assertEquals(5, status().step(), "one less is not one more");
        onFx(() -> {
            lists.add(list.id(), taken);
            return null;
        });
        await("any change is asked for", () -> status().step() == 6 && looking());
        Stagehand.get().set("chart", "Intervall", "5 Minuten");
        await("all of it was noticed", () -> card().startsWith("Zum Merken"));
    }

    @Test void inAListThatDrivesOtherWindowsTheDoubleClickCounts() throws Exception {
        start(say("Das ist die Watchlist.", new Act.Open("watchlist", null)), task("Klick in der Watchlist doppelt auf einen Wert.", new Goal.Selected("watchlist", "", "")));
        await("it is the user's turn", () -> status().step() == 2 && looking());
        // Narrow as it stands in the lesson the watchlist is a list, wide a table.
        Control list = (Control) (node("watchlist-lines") == null ? node("watchlist-entries") : node("watchlist-lines"));
        onFx(() -> {
            if (list instanceof TableView<?> table) table.getSelectionModel().clearAndSelect(1);
            else ((ListView<?>) list).getSelectionModel().clearAndSelect(1);
            return null;
        });
        Thread.sleep(700);
        assertEquals(2, status().step(), "a marked row changes no other window yet");
        onFx(() -> {
            list.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
            return null;
        });
        await("it was noticed", () -> card().startsWith("Zum Merken"));
    }

    @Test void settingsGoBackWhenItEnds() throws Exception {
        Stagehand hands = Stagehand.get();
        String list = hands.value("watchlist", "Watchlist").orElseThrow(), chosen = list.equals("Demo-Werte") ? "Demo-US-Werte" : "Demo-Werte";
        HELD.add("Steht jetzt");
        start(say("Steht jetzt anders.", new Act.Open("watchlist", null), new Act.Put("watchlist", "Watchlist", chosen)));
        await("it is set", () -> hands.value("watchlist", "Watchlist").orElse("").equals(chosen));
        press("lesson-stop");
        await("the lesson is over", () -> player().running().isEmpty());
        assertEquals(list, hands.value("watchlist", "Watchlist").orElse(""));
    }

    @Test void theUserGoesElsewhereAndComesBack() throws Exception {
        String mine = active();
        HELD.add("Lange");
        start(say("Lange Erklärung zum Chart.", new Act.Open("chart", Act.Example.SHARE)), say("Danach."));
        await("it is explained", () -> card().startsWith("Lange") && Stagehand.get().window("chart").isPresent());
        String lesson = active();
        assertNotEquals(mine, lesson);
        go(mine);
        await("the lesson waits", () -> status().paused());
        desk.shot("lesson-paused.png");
        go(lesson);
        await("it goes on", () -> !status().paused());
        go(mine);
        await("the lesson waits again", () -> status().paused());
        press("lesson-pause");
        await("the bar brings it back", () -> active().equals(lesson) && !status().paused());
        // Closing its tab ends it, and the user stays where they are.
        execute(new WorkspaceCommand.ClosePerspective(lesson));
        await("the lesson is over", () -> player().running().isEmpty());
        assertFalse(perspectives().contains("Trading-Schule"));
    }

    @Test void aQuestionInBetween() throws Exception {
        HELD.add("Lange");
        start(say("Davor."), say("Lange Erklärung zum Chart."), say("Danach."));
        await("it is explained", () -> card().startsWith("Lange"));
        press("lesson-ask");
        await("the lesson waits", () -> status().paused());
        var attached = onFx(() -> List.copyOf(AdvisorComposer.get().attached()));
        assertEquals(1, attached.size());
        assertEquals("Lektion", attached.get(0).kind());
        assertTrue(attached.get(0).details().contains("Schritt 2 von 4") && attached.get(0).details().contains("Gerade erklärt: Lange Erklärung zum Chart."), attached.get(0).details());
        desk.shot("lesson-ask.png");
        // An advisor shows the answer in the windows with steps of their own.
        String told = desk.call("view_steps", Map.of("title", "Antwort", "steps", List.of(Map.of("say", "Hier."))));
        assertNotNull(told);
        assertTrue(status().paused());
        assertEquals(2, status().step());
        press("lesson-pause");
        await("the lesson is there again", () -> card().startsWith("Lange") && !status().paused());
        HELD.clear();
        await("it goes on", () -> card().startsWith("Zum Merken"));
    }

    @Test void anAdvisorOffersALessonAndGivesIt() throws Exception {
        String offered = desk.call("school_list", Map.of("about", "Wie wähle ich einen Optionsschein aus?"));
        assertTrue(offered.contains("derivate/optionsschein-auswaehlen: Den richtigen Optionsschein finden"), offered);
        HELD.add("Du sagst");
        String begun = desk.call("school_start", Map.of("lesson", "derivate/optionsschein-auswaehlen"));
        assertTrue(begun.contains("beginnt"), begun);
        await("it runs", () -> card().startsWith("Du sagst"));
        assertTrue(desk.call("school_control", Map.of("action", "anhalten")).contains("angehalten bei Schritt 1"));
        assertTrue(status().paused());
        HELD.clear();
        HELD.add("Zu einer bekannten Aktie");
        assertTrue(desk.call("school_control", Map.of("action", "fortsetzen")).contains("läuft"));
        await("it goes on", () -> card().startsWith("Zu einer bekannten Aktie"));
        await("the search is open", () -> Stagehand.get().window("warrants").isPresent());
        desk.shot("lesson-warrants.png");
        assertTrue(desk.call("school_control", Map.of("action", "beenden")).contains("wie vorher"));
        await("it is over", () -> player().running().isEmpty());
        assertTrue(desk.call("school_term", Map.of("term", "Omega")).startsWith("Omega"));
        assertTrue(desk.call("school_howto", Map.of("question", "Wie öffne ich einen Chart?")).startsWith("Wie öffne ich einen Chart?"));
    }

    @Test void anInstructionWorksAmongTheUsersOwnWindows() throws Exception {
        Stagehand hands = Stagehand.get();
        String mine = hands.open("chart", "Demo Bank AG");
        String range = hands.value(mine, "Zeitraum").orElseThrow();
        List<String> before = perspectives();
        HowTo howTo = new HowTo("probe", "Wie stelle ich den Zeitraum ein?", List.of(), "chart", "Unten links.",
                List.of(new LessonStep.Say("Hier unten.", List.of(new Act.Open("chart", null), new Act.Put("chart", "Zeitraum", "1 Jahr"),
                        new Act.Point("chart", "Zeitraum", "")), "")), "programm/erste-schritte");
        onFx(() -> {
            player().howTo(howTo);
            return null;
        });
        await("it is shown", () -> card().startsWith("Hier unten") && hands.value(mine, "Zeitraum").orElse("").equals("1 Jahr"));
        assertEquals(before, perspectives(), "no windows of its own");
        await("the lesson behind it is offered", () -> node("lesson-next") != null);
        desk.shot("howto.png");
        press("lesson-done");
        await("it is over", () -> player().running().isEmpty());
        assertEquals(range, hands.value(mine, "Zeitraum").orElse(""));
        hands.close(mine);
    }

    @Test void anOrderIsGivenInThePracticeAccount() throws Exception {
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        var accounts = desk.context().accountOverview();
        await("the bank's depot is there", () -> onFx(() -> accounts.bankAccountProperty().get() != null));
        AccountId bank = onFx(() -> accounts.bankAccountProperty().get());
        String mine = active();
        onFx(() -> {
            accounts.select(bank);
            return null;
        });
        start(say("Hier gibst du Orders auf.", new Act.Open("order", null)),
                task("Gib eine Limit-Order auf.", new Goal.PracticeOrder(Goal.PracticeOrder.Side.BUY, Goal.PracticeOrder.Type.LIMIT)));
        await("it is the user's turn", () -> looking());
        AccountId own = onFx(() -> accounts.selectedProperty().get());
        assertTrue(practice.own(own), "nothing in a lesson reaches a bank");
        String lesson = active();
        go(mine);
        await("among their own windows it is the user's depot", () -> onFx(() -> bank.equals(accounts.selectedProperty().get())));
        go(lesson);
        await("back in the lesson they practise", () -> looking() && onFx(() -> own.equals(accounts.selectedProperty().get())));
        int given = practice.broker().practiceOrders(own).size();
        press("lesson-help");
        await("the hint is there", () -> onCard(".article-note", note -> ((Label) note).getText()).contains("So geht es."));
        press("lesson-help");
        await("the ticket is filled in", () -> onFx(() -> DemoDesk.control("order-limit", TextField.class).filter(limit -> !limit.getText().isEmpty()).isPresent()));
        await("the button is framed", () -> onFx(() -> Spotlight.get().target() != null));
        Thread.sleep(700);
        desk.shot("lesson-order.png");
        assertEquals(given, practice.broker().practiceOrders(own).size(), "sending is left to the user");
        assertTrue(looking());
        DemoDesk.press("order-send");
        DemoDesk.press("order-confirm-send");
        await("it is noticed", () -> card().startsWith("Zum Merken"));
        assertEquals(given + 1, practice.broker().practiceOrders(own).size());
        press("lesson-done");
        await("the lesson is over", () -> player().running().isEmpty());
        assertEquals(bank, onFx(() -> accounts.selectedProperty().get()), "the depot the user had chosen");
    }

    /** "Üben" in the search for products chooses the practice account, though no step of the lesson opens the ticket itself. */
    @Test void afterPractisingAProductTheDepotIsTheUsersAgain() throws Exception {
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        var accounts = desk.context().accountOverview();
        await("the bank's depot is there", () -> onFx(() -> accounts.bankAccountProperty().get() != null));
        AccountId bank = onFx(() -> accounts.bankAccountProperty().get());
        onFx(() -> {
            accounts.select(bank);
            return null;
        });
        start(say("Rechne den Schein durch.", new Act.Open("warrants", Act.Example.SHARE)),
                say("Ein Klick auf Üben füllt die Order aus.", new Act.Press("warrants", "Üben"), new Act.Point("order", "Menge", "")));
        await("the ticket is filled in", () -> onFx(() -> DemoDesk.control("order-limit", TextField.class).filter(limit -> !limit.getText().isEmpty()).isPresent()));
        assertTrue(onFx(() -> practice.own(accounts.selectedProperty().get())), "nothing in a lesson reaches a bank");
        await("that was all", () -> card().startsWith("Zum Merken"));
        press("lesson-done");
        await("the lesson is over", () -> player().running().isEmpty());
        assertEquals(bank, onFx(() -> accounts.selectedProperty().get()), "the depot the user had chosen");
    }

    /** The lesson the program offers first: shown in the search window, then done by the user, and nothing of it stays. */
    @Test void theRightWarrantIsFoundOnceByTheAdvisorAndOnceByTheUser() throws Exception {
        Stagehand hands = Stagehand.get();
        PracticeDesk practice = desk.services().find(PracticeDesk.class).orElseThrow();
        var accounts = desk.context().accountOverview();
        await("the bank's depot is there", () -> onFx(() -> accounts.bankAccountProperty().get() != null));
        AccountId bank = onFx(() -> accounts.bankAccountProperty().get());
        onFx(() -> {
            accounts.select(bank);
            return null;
        });
        String mine = active(), search = hands.open("warrants", "DEMOA1");
        List<String> before = perspectives();
        hands.set(search, "Ansicht", "Vorschläge");
        hands.set(search, "Kursziel", "+12 %");
        hands.set(search, "Bis wann", "6 Monate");
        await("the user's own search", () -> hands.value(search, "Kursziel").orElse("").contains("(+12 %)"));
        Map<String, String> said = hands.settings(search);

        HELD.addAll(List.of("Sagen wir", "Aus den Calls", "Die Order ist fertig"));
        school().start("derivate/optionsschein-auswaehlen");
        await("the search is explained", () -> player().running().isPresent() && status().step() >= 2);
        await("the advisor says what he expects", () -> card().startsWith("Sagen wir"));
        await("how far", () -> hands.value("warrants", "Kursziel").orElse("").contains("(+5 %)"));
        await("until when", () -> hands.value("warrants", "Bis wann").orElse("").contains("2 Monat"));
        await("the products follow", () -> hands.missing("warrants", "Zeile 1").isEmpty());
        desk.shot("lesson-find-shown.png");
        press("lesson-ask");
        await("a question in between", () -> status().paused());
        String lesson = active();
        go(mine);
        await("among their own windows the user's own words apply", () -> hands.value(search, "Kursziel").orElse("").contains("(+12 %)"));
        go(lesson);
        await("back in the lesson it is what the advisor said", () -> hands.value("warrants", "Kursziel").orElse("").contains("(+5 %)"));
        press("lesson-pause");
        await("it goes on", () -> !status().paused());
        HELD.remove("Sagen wir");

        await("the running time is asked", () -> onCard(".answer", node -> node).size() == 3);
        answer("Drei Monate oder mehr");
        await("the user says what they expect", () -> card().startsWith("Jetzt du") && looking());
        press("lesson-help");
        press("lesson-help");
        await("the choice is framed", () -> onFx(() -> Spotlight.get().target() != null));
        desk.shot("lesson-find-task.png");
        hands.set("warrants", "Ich erwarte: Die Aktie", "fällt");
        await("it is noticed", () -> card().startsWith("Aus den Calls"));
        await("there are puts now", () -> hands.read("warrants", 5, 1, "").contains("Put "));
        HELD.remove("Aus den Calls");
        await("one is to be chosen", () -> card().startsWith("Such dir") && looking());
        hands.select(hands.window("warrants").orElseThrow(), "2", "");
        await("it goes on to the ticket", () -> card().startsWith("Und jetzt der letzte Schritt") && looking());
        desk.shot("lesson-find-practise.png");
        AccountId own = onFx(() -> accounts.selectedProperty().get());
        assertTrue(practice.own(own), "nothing in a lesson reaches a bank");
        int given = practice.broker().practiceOrders(own).size();
        DemoDesk.press("finder-practise");
        await("the ticket is explained", () -> card().startsWith("Die Order ist fertig"));
        await("it is filled in", () -> onFx(() -> DemoDesk.control("order-limit", TextField.class).filter(limit -> !limit.getText().isEmpty()).isPresent()));
        Thread.sleep(700);
        desk.shot("lesson-find-ticket.png");
        assertEquals(given, practice.broker().practiceOrders(own).size(), "sending is left to the user");
        HELD.clear();
        await("the last question", () -> card().startsWith("Drei Scheine"));
        answer("6 Monate Laufzeit, Basispreis nah am Kurs, Spanne 1 Prozent");
        await("the exercise on old prices", () -> card().isEmpty() || !onFx(() -> desk.stage().getScene().getRoot().lookup("#step-card").isVisible()));
        press("lesson-forward");
        await("the sentence to remember", () -> card().startsWith("Zum Merken"));
        press("lesson-done");
        await("the lesson is over", () -> player().running().isEmpty());

        assertEquals(before, perspectives());
        assertEquals(mine, active());
        await("the user's own search again", () -> hands.value(search, "Kursziel").orElse("").contains("(+12 %)"));
        for (String setting : List.of("Ich erwarte: Die Aktie", "Bis wann", "Produktart", "Emittent")) assertEquals(said.get(setting), hands.value(search, setting).orElse(""), setting);
        assertEquals(bank, onFx(() -> accounts.selectedProperty().get()), "the depot the user had chosen");
        hands.close(search);
    }

    @Test void anExerciseOnOldPricesFillsTheDesk() throws Exception {
        start(new LessonStep.Replay("stopp-setzen", 1, "Jetzt übst du."), say("Danach."));
        await("the exercise is there", () -> onFx(() -> desk.stage().getScene().getRoot().lookup(".replay-main") instanceof ButtonBase main
                && main.isVisible() && main.getText().length() > 3));
        await("nothing lies over it", () -> onFx(() -> !desk.stage().getScene().getRoot().lookup("#step-card").isVisible()));
        desk.shot("lesson-replay.png");
        press("lesson-forward");
        await("it is skipped", () -> card().startsWith("Zum Merken"));
        await("nothing of it is left", () -> onFx(() -> desk.stage().getScene().getRoot().lookup(".replay-main") == null));
    }
}
