package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.daily.ReportCard;
import com.aresstack.aitrader.application.daily.ReportWish;
import com.aresstack.aitrader.application.today.TodayContent;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.ui.Ui;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The report on the page "Heute", used at breakfast: one click to listen, another one to the sentence behind a point. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class ReportCardInProgramTest {
    /** Tuesday, eight o'clock in Frankfurt. */
    private static final String BREAKFAST = "2026-03-03T07:00:00Z";
    /** The same day, twenty past ten at night: New York has closed. */
    private static final String NIGHT = "2026-03-03T21:20:00Z";

    @TempDir Path home;
    private final SilentVoice voice = new SilentVoice();
    private DemoDesk program;
    private Newsroom room;

    @BeforeEach void open() throws Exception {
        open(home, BREAKFAST);
    }

    private void open(Path folder, String time) throws Exception {
        program = DemoDesk.start(folder, time);
        room = program.services().find(Newsroom.class).orElseThrow();
        room.speakWith(() -> voice);
        await("the card", () -> content() != null);
    }

    @AfterEach void close() throws Exception {
        voice.said.forEach(SilentVoice.Said::over);
        program.close();
    }

    @Test void oneClickWritesTheReportAndReadsItAndAPointLeadsToItsSentence() throws Exception {
        assertEquals("mit den Daten von jetzt", content().head().note(), "nobody has written it yet");
        click(content().head());
        await("the voice", () -> !voice.said.isEmpty() && voice.said.getFirst().complete());
        DailyReport report = room.reports().current().orElseThrow();
        assertFalse(report.author().asked(), "one click costs nothing");
        assertEquals("Morgenbericht", onFx(() -> control("daily-title", Label.class).orElseThrow().getText()));
        press("daily-play");
        await("silence", () -> voice.said.getFirst().brokenOff);

        await("the card knows it", () -> content().head().note().equals("Stand 8:00 Uhr"));
        assertTrue(content().head().change().endsWith("Minuten"), content().head().change());
        TodayLine point = content().lines().getLast();
        assertTrue(point.key().startsWith("watch-"), point.key());
        click(point);
        DailyReport.Passage told = report.telling(ReportWish.of(point.target().reference()).fact()).orElseThrow();
        await("its sentence is marked: " + told.sentence(), () -> marked().equals(List.of(told.at())));
        await("and in view", () -> onFx(() -> control("daily-scroll", ScrollPane.class).orElseThrow().getVvalue() > 0.5));
        program.shot("daily-card-point");
        assertEquals(1, voice.said.size(), "a point is there to be read");
    }

    @Test void atNightNothingIsExpectedOfADayThatIsOver() throws Exception {
        program.close();
        open(home.resolve("night"), NIGHT);
        assertEquals("Abendbericht", content().title());
        assertEquals(DailyKind.BEFORE_NEW_YORK, room.reports().newest().orElseThrow().kind(), "nobody has written the one of the evening yet");
        assertEquals(List.of(), content().lines().stream().filter(line -> line.key().startsWith("watch-MARKET") || line.key().startsWith("watch-HOLDS") || line.key().startsWith("watch-RECOVERS"))
                .map(line -> line.text() + ": " + line.note()).toList());
        program.shot("daily-card-night");
    }

    /** Every perspective keeps its own windows. The one nobody sees must not begin to speak. */
    @Test void onlyTheWindowInSightAnswers() throws Exception {
        activate("market");
        Stagehand.get().open("Investmentanalyse", "");
        await("its report", () -> onFx(() -> areas().size() == 1 && areas().getFirst().page().shown() != null));
        DailyArea hidden = onFx(() -> areas().getFirst());
        activate(PerspectiveTemplates.TODAY_ID);
        assertFalse(onFx(() -> Ui.inSight(hidden)));

        // That window has had the report written, and the line on the page changes with it.
        await("the card knows it", () -> content().head().note().equals("Stand 8:00 Uhr"));
        click(content().head());
        await("the voice", () -> !voice.said.isEmpty() && voice.said.getFirst().complete());
        assertEquals(ReportReader.State.SILENT, onFx(() -> hidden.page().reader().state()));
        assertEquals(1, onFx(() -> areas().stream().filter(area -> area != hidden && Ui.inSight(area) && area.page().reader().state() == ReportReader.State.READING).count()));
        assertEquals(1, voice.said.size());
    }

    private void activate(String perspective) throws Exception {
        onFx(() -> program.perspectives().execute(new WorkspaceCommand.ActivatePerspective(perspective)));
        await("the perspective " + perspective, () -> onFx(() -> program.perspectives().activeId()).equals(perspective));
    }

    // ── What is on screen ───────────────────────────────────────

    /** What the card shows; null while it is not there or still loading. */
    private TodayContent content() throws Exception {
        TodayOverview overview = program.services().find(TodayOverview.class).orElseThrow();
        return onFx(() -> overview.page().cards().stream().filter(card -> card.key().equals(ReportCard.KEY) && !card.loading()).map(TodayOverview.Shown::content).findFirst().orElse(null));
    }

    private List<Node> nodes(String style) {
        return program.stage().getScene().getRoot().lookupAll(style).stream().filter(Node.class::isInstance).map(Node.class::cast).toList();
    }

    /** What a real click on a line does; the line is found by what it says. */
    private void click(TodayLine line) throws Exception {
        String says = Stream.of(line.lead(), line.text(), line.note(), line.value(), line.change()).filter(part -> !part.isBlank()).collect(Collectors.joining(", "));
        await("on the page: " + says, () -> onFx(() -> nodes(".today-lead").stream().anyMatch(node -> says.equals(node.getAccessibleText()) && Ui.inSight(node))));
        onFx(() -> {
            Node node = nodes(".today-lead").stream().filter(each -> says.equals(each.getAccessibleText())).findFirst().orElseThrow();
            Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, true, null));
            return null;
        });
    }

    private List<DailyArea> areas() {
        return nodes(".daily").stream().filter(DailyArea.class::isInstance).map(DailyArea.class::cast).toList();
    }

    /** The marked sentences by their place in their part of the report. */
    private List<Integer> marked() throws Exception {
        return onFx(() -> nodes(".report-text").stream().map(ReportText.class::cast).map(ReportText::marked).filter(sentence -> sentence >= 0).toList());
    }
}
