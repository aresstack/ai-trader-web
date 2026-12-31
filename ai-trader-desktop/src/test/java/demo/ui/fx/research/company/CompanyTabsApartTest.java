package demo.ui.fx.research.company;

import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.CompanyTab;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.research.briefing.Questions;
import javafx.scene.Node;
import javafx.scene.Parent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static demo.ui.fx.research.company.ListUser.click;
import static demo.ui.fx.research.company.ListUser.row;
import static demo.ui.fx.research.company.ListUser.texts;
import static demo.ui.fx.research.company.ListUser.unfolded;
import static org.junit.jupiter.api.Assertions.*;

/** The tabs of "Unternehmen" in windows of their own: each goes there as it is, and nobody is asked for its contents again. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class CompanyTabsApartTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void start() throws Exception {
        desk = DemoDesk.open(home, "2026-03-02T15:00:00Z");
    }

    @AfterAll static void stop() throws Exception {
        desk.close();
    }

    @AfterEach void shut() throws Exception {
        // One closed window hands its tabs to the next.
        for (String panel = any(); panel != null; panel = any()) desk.run(new WorkspaceCommand.ClosePanel(panel));
    }

    private static String any() throws Exception {
        return onFx(() -> desk.workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.COMPANY).map(PanelState::panelId).findFirst().orElse(null));
    }

    private static String open(PanelKind entry, String security) throws Exception {
        return desk.run(WorkspaceCommand.OpenInstrumentPanel.of(entry, desk.instrument(security), null));
    }

    private static List<CompanyTab> views(String panel) throws Exception {
        return onFx(() -> desk.workspace().state().panel(panel).map(state -> ((PanelSettings.CompanySettings) state.settings()).tabs()).orElse(null));
    }

    private static Parent window(String panel) {
        return (Parent) desk.stage().getScene().getRoot().lookup("#company-" + panel);
    }

    private static Node part(String panel, String id, String text) throws Exception {
        await(id + " says " + text, () -> onFx(() -> window(panel) != null && window(panel).lookup("#" + id) != null
                && texts(window(panel).lookup("#" + id)).stream().anyMatch(line -> line.contains(text))));
        return onFx(() -> window(panel).lookup("#" + id));
    }

    @Test void aTabTakesAlongWhatItShowsAndNobodyIsAskedAgain() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        Node list = part(panel, "analyst-ratings", "Musterbank");
        click(list, "Musterbank");
        await("the reason", () -> onFx(() -> texts(row(list, "Musterbank")).stream().anyMatch(text -> text.contains("frei erfunden"))));
        try (Questions questions = Questions.about(desk, desk.instrument("DEMO-ARVX"))) {
            String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, "ANALYSTS"));
            assertEquals(List.of(CompanyTab.ANALYSTS), views(apart));
            assertEquals(List.of(CompanyTab.PROFILE, CompanyTab.BALANCE, CompanyTab.FORECAST, CompanyTab.DIVIDENDS, CompanyTab.FIGURES), views(panel));
            assertSame(list, onFx(() -> window(apart).lookup("#analyst-ratings")), "the table itself is there, without waiting");
            assertEquals(1, onFx(() -> unfolded(list).size()), "what was open stays open");
            assertNull(onFx(() -> window(panel).lookup("#analyst-ratings")));
            assertFalse(onFx(() -> window(apart).lookup(".tab-row").isVisible()), "one tab is no choice");
            assertNull(onFx(() -> window(panel).lookup("#tab-analysts")));
            part(panel, "company-figures", "1 Woche");

            // What stands in it does what it did, now in its new window.
            click(onFx(() -> window(apart).lookup("#sort-house")));
            assertEquals("Analyse-Kontor Demo", ListUser.names(list).getFirst());
            Thread.sleep(800);
            assertEquals(1, onFx(() -> unfolded(list).size()), "its own answers have come and changed nothing");

            // And back again.
            desk.run(new WorkspaceCommand.MoveTab(apart, "ANALYSTS", panel));
            assertNull(views(apart), "the window without a tab has closed");
            assertSame(list, onFx(() -> window(panel).lookup("#analyst-ratings")));
            assertEquals(List.of(CompanyTab.values()), views(panel), "in its usual place");
            assertEquals(1, onFx(() -> unfolded(list).size()));
            desk.run(new WorkspaceCommand.Undo());
            await("the way back", () -> views(apart) != null);
            assertSame(list, onFx(() -> window(apart).lookup("#analyst-ratings")));
            Thread.sleep(800);
            assertEquals(List.of(), questions.asked(), "nobody has been asked for anything");
        }
    }

    /** Whoever closes a view that was taken out puts it back; it is not gone. */
    @Test void aClosedWindowHandsItsTabBackAsItIs() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-ARVX");
        Node list = part(panel, "analyst-ratings", "Musterbank");
        try (Questions questions = Questions.about(desk, desk.instrument("DEMO-ARVX"))) {
            String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, "ANALYSTS"));
            click(list, "Musterbank");
            assertEquals(1, onFx(() -> unfolded(list).size()));
            desk.run(new WorkspaceCommand.ClosePanel(apart));
            assertEquals(List.of(CompanyTab.values()), views(panel));
            assertNotNull(onFx(() -> window(panel).lookup("#tab-analysts")));
            click(onFx(() -> window(panel).lookup("#tab-analysts")));
            assertSame(list, onFx(() -> window(panel).lookup("#analyst-ratings")));
            assertEquals(1, onFx(() -> unfolded(list).size()), "what was open stays open");
            Thread.sleep(800);
            assertEquals(List.of(), questions.asked());
        }
    }

    @Test void windowsOfOneColourGoOnTogetherAndTheLastOneToCloseEndsIt() throws Exception {
        String panel = open(PanelKind.COMPANY, "DEMO-ARVX");
        desk.run(new WorkspaceCommand.LinkPanel(panel, ColourGroup.GREEN.id()));
        String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, "ANALYSTS"));
        part(panel, "company-profile", "Verkauft Bürosoftware");
        part(apart, "company-analysts", "");
        Instrument next = desk.instrument("DEMO-QNDL");
        desk.run(WorkspaceCommand.AssignInstrument.of(apart, next, null));
        part(panel, "company-profile", "Hilft Firmen");
        part(apart, "company-analysts", "");
        assertEquals("Quandelis Software – Unternehmen", onFx(() -> desk.panel(panel).title().getValue()));
        assertEquals("Quandelis Software – Analysten", onFx(() -> desk.panel(apart).title().getValue()));
        assertTrue(Questions.watched(desk, next));
        await("nobody looks at the former one any more", () -> !Questions.watched(desk, desk.instrument("DEMO-ARVX")));

        // Each window that closes hands its tabs on, the last one takes them along and nobody asks any more.
        desk.run(new WorkspaceCommand.ClosePanel(panel));
        assertEquals(List.of(CompanyTab.values()), views(apart));
        assertTrue(Questions.watched(desk, next));
        desk.run(new WorkspaceCommand.ClosePanel(apart));
        await("nobody looks at this one either", () -> !Questions.watched(desk, next));
    }

    /** The tab goes before anything has been read, and while it is being read anew: what comes finds it in its new window. */
    @Test void anAnswerFindsTheTabInItsNewWindow() throws Exception {
        String panel = open(PanelKind.ANALYSTS, "DEMO-RLBN");
        String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, "ANALYSTS"));
        part(panel, "company-figures", "1 Woche");
        part(apart, "company-analysts", "");
        onFx(() -> {
            desk.panel(apart).refresh();
            assertTrue(texts(window(apart)).contains("Wird aktualisiert …"), texts(window(apart)).toString());
            return desk.workspace().execute(new WorkspaceCommand.MoveTab(apart, "ANALYSTS", panel));
        });
        await("back in its window", () -> views(apart) == null);
        click(onFx(() -> window(panel).lookup("#tab-analysts")));
        part(panel, "company-analysts", "");
        await("and read anew", () -> onFx(() -> !texts(window(panel)).contains("Wird aktualisiert …")));
    }

    @Test void aWindowWithoutAViewForAnIndexSaysSo() throws Exception {
        String panel = open(PanelKind.COMPANY, "DEMO-ARVX");
        String apart = desk.run(new WorkspaceCommand.TakeOutTab(panel, "FIGURES"));
        part(apart, "company-figures", "1 Woche");
        desk.run(WorkspaceCommand.AssignInstrument.of(panel, desk.instrument("DEMO-IX"), null));
        await("why there is nothing, and where to go instead", () -> onFx(() -> texts(window(panel)).containsAll(
                List.of("Ein Index ist keine Firma. Das gibt es bei den Aktien darin.", "Aktien ansehen"))));
        desk.run(WorkspaceCommand.AssignInstrument.of(apart, desk.instrument("DEMO-IX"), null));
        part(apart, "company-figures", "1 Woche");
        desk.shot("company-index-apart.png");
        // With the figures back there is something to see again, and the next share has it all.
        desk.run(new WorkspaceCommand.MoveTab(apart, "FIGURES", panel));
        part(panel, "company-figures", "1 Woche");
        assertTrue(onFx(() -> window(panel).lookup("#tab-profile").isDisabled()));
        desk.run(WorkspaceCommand.AssignInstrument.of(panel, desk.instrument("DEMO-ARVX"), null));
        await("everything about the share", () -> onFx(() -> !window(panel).lookup("#tab-profile").isDisabled()));
        click(onFx(() -> window(panel).lookup("#tab-profile")));
        part(panel, "company-profile", "Verkauft Bürosoftware");
    }
}
