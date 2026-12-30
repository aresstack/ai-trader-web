package demo.ui.fx.research.ideas;

import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.ideas.IdeaResults;
import com.aresstack.aitrader.application.ideas.IdeaText;
import com.aresstack.aitrader.application.ideas.SourceChoice;
import com.aresstack.aitrader.application.ideas.TradeIdeas;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.TradeIdea;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.theme.ThemeManager;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The idea book in the running demo program: what became of every idea, and who was right. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class IdeaBookInProgramTest {
    @TempDir Path home;
    private DemoDesk program;
    private long calmSince;

    @AfterEach void close() throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(Theme.METAL);
            return null;
        });
        if (program != null) program.close();
    }

    private IdeasDesk desk() {
        return program.services().find(IdeasDesk.class).orElseThrow();
    }

    private TradeIdeas ideas() {
        return desk().ideas();
    }

    private static String text(String id) throws Exception {
        return onFx(() -> control(id, Labeled.class).map(Labeled::getText).orElse("")).replace('\u00a0', ' ');
    }

    private void size(double width, double height) throws Exception {
        onFx(() -> {
            program.stage().setWidth(width);
            program.stage().setHeight(height);
            return null;
        });
        Thread.sleep(500);
    }

    private static void pick(String menu, String item) throws Exception {
        onFx(() -> {
            control(menu, MenuButton.class).orElseThrow().getItems().stream().filter(one -> one.getText().startsWith(item)).findFirst().orElseThrow().fire();
            return null;
        });
    }

    private static void look(Theme theme) throws Exception {
        onFx(() -> {
            ThemeManager.get().preview(theme);
            return null;
        });
        Thread.sleep(300);
    }

    private static void choose(BoardLine line) throws Exception {
        onFx(() -> {
            IdeaList list = control("ideas-list", IdeaList.class).orElseThrow();
            BoardLine there = list.getItems().stream().filter(one -> one.key().equals(line.key())).findFirst().orElseThrow();
            list.scrollTo(there);
            list.getSelectionModel().select(there);
            return null;
        });
    }

    /** All prices are there and measured and no further run is on its way; a run follows its cause within a second. */
    private boolean settled() {
        EvidenceStatus measured = program.services().find(Evidence.class).orElseThrow().status();
        boolean calm = measured.state() == EvidenceStatus.State.READY && measured.securities() > 66 && desk().pending().isEmpty() && !ideas().progress().running();
        if (!calm) calmSince = 0;
        else if (calmSince == 0) calmSince = System.nanoTime();
        return calm && System.nanoTime() - calmSince > 1_200_000_000L;
    }

    private static List<BoardLine> lines() throws Exception {
        return onFx(() -> List.copyOf(control("ideas-list", IdeaList.class).orElseThrow().getItems()));
    }

    private static List<String> past(List<BoardLine> lines) {
        return lines.stream().filter(line -> line instanceof BoardLine.Past).map(BoardLine::key).toList();
    }

    private static String percent(double value) {
        return IdeaText.percent(value).replace('\u00a0', ' ');
    }

    @Test void theBookSaysWhatBecameOfEveryIdeaAndWhoWasRight() throws Exception {
        program = DemoDesk.open(home);
        await("the book of the demo", () -> ideas().results().all().closed() > 0);
        await("all prices are looked at", this::settled);
        IdeaResults results = ideas().results();
        List<IdeaEntry> entries = ideas().book().entries();
        List<IdeaEntry> ended = entries.stream().filter(entry -> !entry.open()).toList();
        assertTrue(results.all().targets() > 0 && results.all().stops() > 0 && results.all().gains() < results.all().closed(), "gains and losses: " + results.all());
        assertTrue(results.authors().size() > 1, "ideas of the rules and of advisors: " + results.authors());

        // The balance of all ideas: figures, course, sources, authors and products.
        String window = Stagehand.get().open(PanelKind.IDEAS, null);
        Stagehand.get().maximise(window, true);
        pick("ideas-mode", "Bilanz");
        await("the balance", () -> text("balance-name").equals("Alle Ideen"));
        assertTrue(text("balance-sentence").contains(percent(results.all().mean())) && text("balance-sentence").contains(percent(results.all().market())), text("balance-sentence"));
        List<BoardLine> lines = lines();
        assertTrue(lines.getFirst() instanceof BoardLine.Balance balance && balance.results().equals(results), lines.getFirst().toString());
        assertEquals(entries.size(), past(lines).size(), "every idea ever written down is there");
        assertEquals(ideas().sources().size(), onFx(() -> control("ideas-sources", ShortTable.class).orElseThrow().getItems().size()));
        assertEquals(results.authors(), onFx(() -> List.copyOf(control("ideas-authors", ShortTable.class).orElseThrow().getItems())));
        String read = Stagehand.get().read(window, 60, 0, "").toString().replace('\u00a0', ' ');
        for (String part : List.of("Quellen (", "Regeln und Berater (", "Aktie oder Schein (", "Verlauf der Ideen", "Vorschlag eines Beraters")) {
            assertTrue(read.contains(part), part + " is missing in " + read);
        }
        Thread.sleep(600);
        size(1366, 768);
        program.shot("ideas-balance-metal-small.png");
        size(1920, 1080);
        program.shot("ideas-balance-metal-large.png");
        look(Theme.DARK);
        program.shot("ideas-balance-dark-large.png");

        // An advisor asked how good the ideas are names the same figures.
        String told = program.call("ideas_results", Map.of()).replace('\u00a0', ' ');
        assertTrue(told.contains(results.all().closed() + " beendet") && told.contains("im Mittel " + percent(results.all().mean())), told);

        // Only the ideas of one advisor.
        IdeaResults.Line advisor = results.authors().stream().filter(line -> !line.id().equals(TradeIdea.RULES)).findFirst().orElseThrow();
        pick("ideas-scope", "Berater " + advisor.name());
        await("the advisor's balance", () -> text("balance-name").equals("Berater " + advisor.name()));
        assertEquals(entries.stream().filter(entry -> entry.idea().author().equals(advisor.id())).map(entry -> "past:" + entry.idea().id()).sorted().toList(),
                past(lines()).stream().sorted().toList());
        assertTrue(text("balance-sentence").contains(percent(advisor.mean())), text("balance-sentence"));
        Thread.sleep(300);
        program.shot("ideas-balance-advisor.png");
        pick("ideas-scope", "Alle Ideen");

        // An idea that ended: how, with the share and with the warrant.
        IdeaEntry stopped = ended.stream().filter(entry -> entry.outcome().state() == IdeaOutcome.State.STOP).findFirst().orElseThrow();
        choose(new BoardLine.Past(stopped));
        await("the old idea is explained", () -> text("idea-name").equals(stopped.idea().security().name()));
        assertTrue(text("idea-end").startsWith(IdeaText.ended(stopped.outcome())), text("idea-end"));
        Thread.sleep(600);
        program.shot("ideas-past-dark-large.png");
        look(Theme.METAL);

        // The user's word on a source counts at once and can be taken back.
        choose(lines.getFirst());
        TradeIdeas.SourceInfo source = ideas().sources().stream().filter(info -> info.results() != null).findFirst().orElseThrow();
        await("the choice beside the source", () -> onFx(() -> control("ideas-weight-" + source.id(), MenuButton.class).isPresent()));
        pick("ideas-weight-" + source.id(), SourceChoice.OFF.label());
        await("the source is switched off", () -> info(source.id()).choice() == SourceChoice.OFF && info(source.id()).weight().off());
        await("the window says so", () -> text("ideas-weight-" + source.id()).equals(SourceChoice.OFF.label()));
        program.shot("ideas-source-off.png");
        await("the ideas are worked out without it", this::settled);
        pick("ideas-weight-" + source.id(), SourceChoice.AUTOMATIC.label());
        await("its results decide again", () -> info(source.id()).choice() == SourceChoice.AUTOMATIC);

        // Another window asks for an idea of the book by its id.
        onFx(() -> {
            desk().show(null, ended.getLast().idea().id());
            return null;
        });
        await("the oldest idea", () -> text("idea-name").equals(ended.getLast().idea().security().name()) && !text("idea-end").isEmpty());
        assertTrue(onFx(() -> control("idea-practice", ButtonBase.class).isEmpty()), "an old idea is not practised any more");
    }

    private TradeIdeas.SourceInfo info(String id) {
        return ideas().sources().stream().filter(info -> info.id().equals(id)).findFirst().orElseThrow();
    }
}
