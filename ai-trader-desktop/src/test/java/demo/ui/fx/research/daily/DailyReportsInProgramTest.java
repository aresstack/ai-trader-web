package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.daily.ArchiveRows;
import com.aresstack.aitrader.application.daily.DailyReportStore;
import com.aresstack.aitrader.application.search.ProgramEntry;
import com.aresstack.aitrader.application.search.ProgramSearch;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import com.aresstack.aitrader.domain.briefing.daily.DailyReport;
import com.aresstack.aitrader.domain.briefing.daily.DailySection;
import com.aresstack.aitrader.domain.school.Act;
import com.aresstack.aitrader.domain.school.HowTo;
import com.aresstack.aitrader.domain.school.LessonStep;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.school.SchoolFiles;
import demo.ui.fx.ui.SearchField;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.DemoDesk.press;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The reports in the running program: opened, listened to, looked up and written again, the way somebody does it at breakfast. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class DailyReportsInProgramTest {
    private static final String WINDOW = "Investmentanalyse";

    @TempDir Path home;
    private final SilentVoice voice = new SilentVoice();
    private DemoDesk program;
    private Newsroom room;
    private String window;

    @BeforeEach void open() throws Exception {
        program = DemoDesk.open(home);
        room = program.services().find(Newsroom.class).orElseThrow();
        room.speakWith(() -> voice);
        size(1366, 768);
        window = Stagehand.get().open(WINDOW, "");
        program.run(new WorkspaceCommand.MaximizePanel(window, true));
        await("the report of now, without a click", () -> title().equals("Vor New York") && onFx(() -> control("daily-play", ButtonBase.class).filter(play -> !play.isDisabled()).isPresent()));
    }

    @AfterEach void close() throws Exception {
        voice.said.forEach(SilentVoice.Said::over);
        program.close();
    }

    @Test void oneButtonReadsItAloudAndTheWindowsComeAlong() throws Exception {
        DailyReport report = room.reports().newest().orElseThrow();
        assertFalse(report.author().asked(), "opening the page costs nothing");
        press("daily-play");
        SilentVoice.Said trade = stretch(1);
        assertEquals(ReportScriptTest.voice("handel"), trade.voice);
        trade.sounds(trade.pieces.get(2));
        await("the sentence is marked", () -> {
            assertFalse(trade.brokenOff, "nobody has stopped it");
            return marked() == 1;
        });
        press("daily-play");
        await("silence", () -> trade.brokenOff);

        // Further on in the report, with the windows it speaks about.
        press("daily-forward");
        press("daily-windows");
        await("remembered", () -> room.preferences().current().windows());
        press("daily-play");
        SilentVoice.Said research = stretch(2);
        assertEquals("Meine Werte.", research.pieces.getFirst());
        List<ReportScript.Line> shares = ReportScript.of(report).lines().stream().filter(line -> line.section() == DailySection.MINE
                && !line.shown().isEmpty() && line.shown().getFirst().place().window() == DailyPlace.Window.CHART).toList();
        Set<String> before = windows().keySet();
        List<String> spoken = new ArrayList<>();
        for (ReportScript.Line line : shares) {
            String security = line.shown().getFirst().subject();
            if (spoken.contains(security)) continue;
            spoken.add(security);
            research.sounds(line.spoken());
            await("one window goes along to " + security, () -> {
                Map<String, String> now = windows();
                now.keySet().removeAll(before);
                return now.size() == 1 && now.values().iterator().next().startsWith(security);
            });
        }
        assertTrue(spoken.size() > 1, "the demo's report speaks of several shares: " + spoken);
        program.shot("daily-in-program-windows");
        String seen = program.call("view_read", Map.of("panel", window));
        assertTrue(seen.contains("Berichte durchsuchen = leer") && seen.contains("Pause · Einen Satz zurück · Weiter zum nächsten Abschnitt"), seen);
        assertTrue(seen.contains("Sätze des Berichts (") && !seen.contains("lädt gerade noch"), seen);

        // Somebody who listens while working somewhere else keeps their desk as it is.
        research.over();
        SilentVoice.Said world = stretch(3);
        program.run(new WorkspaceCommand.MinimizePanel(window, true));
        int open = windows().size();
        world.sounds(world.pieces.get(1));
        Thread.sleep(400);
        assertEquals(open, windows().size());
    }

    @Test void whatWasSaidIsFoundAgain() throws Exception {
        type("Demo Chemie letzte Woche");
        await("sentences", () -> rows().size() > 0 && rows().stream().allMatch(row -> row.found() != null));
        ArchiveRows.Filed first = rows().getFirst();
        assertTrue(first.found().sentence().contains("Demo Chemie"));
        onFx(() -> {
            list().getSelectionModel().select(first);
            return null;
        });
        await("that report", () -> title().equals(first.report().kind().title()) && marked() == 1);
        program.shot("daily-in-program-search");
        String day = onFx(() -> control("daily-title", Label.class).orElseThrow().getText());
        assertFalse(day.isEmpty());
        type("");
        await("all of them again", () -> rows().size() > 10 && rows().stream().allMatch(row -> row.found() == null));

        // The advisors answer "Was hast du letzte Woche dazu gesagt?" from the same archive.
        String said = program.call("report_read", Map.of("text", "Demo Chemie", "from", "2026-02-23", "to", "2026-02-28"));
        assertTrue(said.startsWith("- Samstag, 28. Februar 2026, Wochenbericht von 10:00 Uhr, Meine Werte (Forschungsberater): Demo Chemie hat in dieser Woche "), said);
        String evening = program.call("report_create", Map.of("kind", "abend", "worded", true));
        assertTrue(evening.startsWith("Montag, 2. März 2026, Abendbericht von 12:30 Uhr, aus Daten geschrieben"), evening);
        assertTrue(evening.endsWith("Im Demo-Modus antwortet kein Sprachmodell."), "it says who did not write and why: " + evening);
    }

    @Test void aNewVersionKeepsTheOldOneAndANarrowWindowHidesTheList() throws Exception {
        assertFalse(onFx(() -> control("daily-versions", MenuButton.class).isPresent()), "one version needs no choice");
        onFx(() -> {
            MenuButton write = control("daily-write", MenuButton.class).orElseThrow();
            write.getItems().stream().filter(item -> "daily-write-data".equals(item.getId())).findFirst().orElseThrow().fire();
            return null;
        });
        await("two versions", () -> onFx(() -> control("daily-versions", MenuButton.class).filter(versions -> versions.getItems().size() == 2).isPresent()));
        assertEquals(2, room.reports().list(new DailyReportStore.Query("", room.reports().today(), null, DailyKind.BEFORE_NEW_YORK, 9)).size());

        // Another window beside it leaves less room than the list and a report need.
        size(900, 768);
        await("the list steps aside", () -> onFx(() -> control("daily-all", ButtonBase.class).isPresent() && control("daily-list", ListView.class).isEmpty()));
        program.shot("daily-in-program-narrow");
        press("daily-all");
        await("the list over the report", () -> onFx(() -> control("daily-list", ListView.class).isPresent()));
        program.shot("daily-in-program-narrow-list");
        onFx(() -> {
            Node page = control("daily-scroll", Node.class).orElseThrow();
            Event.fireEvent(page, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ESCAPE, false, false, false, false));
            return null;
        });
        await("gone again", () -> onFx(() -> control("daily-list", ListView.class).isEmpty()));

        // A notice leads to its report, also to an older one.
        DailyReport evening = room.reports().list(new DailyReportStore.Query("", null, null, DailyKind.EVENING, 1)).getFirst();
        room.show(evening.id(), false);
        await("the report of the notice", () -> title().equals("Abendbericht"));
    }

    @Test void theSearchAndTheSchoolLeadThere() throws Exception {
        ProgramSearch search = program.services().find(ProgramSearch.class).orElseThrow();
        assertEquals("Bericht Tagesberichte", search.find("Tagesberichte").getFirst().entry().toString(), "something to read comes before the settings of that name");
        ProgramEntry evening = search.find("Abendbericht").getFirst().entry();
        assertEquals("Bericht Abendbericht", evening.toString());
        onFx(() -> {
            evening.open();
            return null;
        });
        await("the newest evening report", () -> title().equals("Abendbericht"));

        // The instructions of the school point at places by their names on screen. A renamed button shows up here.
        List<HowTo> instructions = SchoolFiles.bundled().content().howTos().stream().filter(howTo -> howTo.window().equals("insight")).toList();
        assertTrue(instructions.size() >= 6, "instructions: " + instructions.size());
        Stagehand hands = Stagehand.get();
        for (HowTo howTo : instructions) for (LessonStep step : howTo.steps()) for (Act act : ((LessonStep.Say) step).acts()) {
            if (act instanceof Act.Put put) hands.set(window, put.setting(), put.value());
            if (act instanceof Act.Point point) assertEquals(Optional.empty(), hands.missing(window, point.target()), howTo.question());
        }
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
    }

    /** The open windows by id, with the security each one shows. */
    private Map<String, String> windows() throws Exception {
        return onFx(() -> {
            Map<String, String> open = new LinkedHashMap<>();
            WorkspaceState state = program.workspace().state();
            for (PanelState panel : state.panels()) open.put(panel.panelId(), state.selectionOf(panel.panelId()).map(selection -> selection.instrument().name()).orElse(""));
            return open;
        });
    }

    private static String title() throws Exception {
        return onFx(() -> control("daily-title", Label.class).map(Label::getText).orElse(""));
    }

    private static void type(String words) throws Exception {
        onFx(() -> {
            control("daily-search", SearchField.class).orElseThrow().setText(words);
            return null;
        });
    }

    @SuppressWarnings("unchecked")
    private static ListView<ArchiveRows.Row> list() {
        return control("daily-list", ListView.class).orElseThrow();
    }

    private static List<ArchiveRows.Filed> rows() throws Exception {
        return onFx(() -> list().getItems().stream().filter(ArchiveRows.Filed.class::isInstance).map(ArchiveRows.Filed.class::cast).toList());
    }

    /** How many parts of the report have a marked sentence. */
    private long marked() throws Exception {
        return onFx(() -> program.stage().getScene().getRoot().lookupAll(".report-text").stream().map(ReportText.class::cast).filter(text -> text.marked() >= 0).count());
    }

    private SilentVoice.Said stretch(int number) throws Exception {
        await("stretch " + number, () -> voice.said.size() >= number && voice.said.get(number - 1).complete());
        return voice.said.get(number - 1);
    }
}
