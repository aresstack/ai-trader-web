package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.demo.app.DemoCompanies;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryFilter.Scope;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.panel.InstrumentActions;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.ui.InstrumentCodeLink;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The news in the running program: what other windows open here, and what a change elsewhere brings. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NewsInProgramTest {
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.open(home);
        desk.run(WorkspaceCommand.OpenPanel.of(PanelKind.NEWS));
        await("the news are there", () -> !news().board().stories().isEmpty() && !news().board().loading() && news().board().readAt() != null);
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    private static NewsDesk news() {
        return desk.services().find(NewsDesk.class).orElseThrow();
    }

    private static StoriesView view() {
        return DemoDesk.control("news", StoriesView.class).orElseThrow();
    }

    /** What the list says above the first story. */
    private static String heading() throws Exception {
        return onFx(() -> view().lookupAll(".story-caption").stream().filter(node -> node.isVisible() && node instanceof Label)
                .min(Comparator.comparingDouble(node -> node.localToScene(0, 0).getY())).map(node -> ((Label) node).getText()).orElse(""));
    }

    @Test void theListFollowsTheSecurityChosenInAnotherWindow() throws Exception {
        for (DemoCompanies.Company company : DemoCompanies.all().subList(0, 3)) {
            Instrument chosen = company.instrument();
            desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, chosen));
            await("the news of " + chosen.name() + ", not of the one before", () -> heading().startsWith("Direkt zu ") && chosen.name().startsWith(heading().substring(10)));
        }
    }

    /** "Wichtiges" is about nobody in particular, so the title names no share. One that is dropped on the window brings its news. */
    @Test void theTitleNamesAShareOnlyWhileTheNewsAreAboutIt() throws Exception {
        Instrument chosen = DemoCompanies.all().get(0).instrument(), dropped = DemoCompanies.all().get(1).instrument(), picked = DemoCompanies.all().get(2).instrument();
        PanelState before = desk.workspace().state().panelOfKind(PanelKind.NEWS).orElseThrow();
        String window = before.panelId();
        desk.run(new WorkspaceCommand.ConfigureNews(window, new NewsSettings(Scope.THIS)));
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, chosen));
        await("the news of " + chosen.name(), () -> isAbout(chosen) && named(window).equals(chosen.name()));
        assertTrue(told(window).startsWith("Fenster " + window + " · Nachrichten · „" + chosen.name() + " – Nachrichten“ · " + chosen.name()), told(window));
        assertTrue(told(window).contains("atchlist"), told(window));

        desk.run(new WorkspaceCommand.ConfigureNews(window, new NewsSettings(Scope.IMPORTANT)));
        await("what matters, and no share in the title", () -> !heading().startsWith("Direkt zu ") && named(window).isEmpty());
        assertEquals("Fenster " + window + " · Nachrichten", told(window).lines().findFirst().orElse(""), "an advisor is told the same");
        desk.run(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, picked));
        Thread.sleep(500);
        assertEquals("", named(window), "a share picked for the other windows changes neither");
        assertEquals("Wichtiges", onFx(() -> ((MenuButton) view().lookup("#news-scope")).getText()));
        String beside = Stagehand.get().open(PanelKind.NEWS.id(), picked.name());
        assertNotEquals(window, beside, "somebody who wants the news of the share does not find them there");
        await("its news in a window of their own", () -> named(beside).equals(picked.name()));
        desk.run(new WorkspaceCommand.ClosePanel(beside));

        desk.run(WorkspaceCommand.AssignInstrument.of(window, dropped, null));
        await("the news of " + dropped.name(), () -> isAbout(dropped) && named(window).equals(dropped.name()));
        assertEquals("Dieser Wert", onFx(() -> ((MenuButton) view().lookup("#news-scope")).getText()));

        desk.run(new WorkspaceCommand.LinkPanel(window, WorkspaceState.FOCUS_GROUP));
        desk.run(new WorkspaceCommand.ConfigureNews(window, (NewsSettings) before.settings()));
    }

    private static boolean isAbout(Instrument instrument) throws Exception {
        return heading().startsWith("Direkt zu ") && instrument.name().startsWith(heading().substring(10));
    }

    /** The security the title of the window names; empty for none. */
    private static String named(String window) throws Exception {
        return onFx(() -> desk.stage().getScene().getRoot().lookup("#instrument-code-" + window) instanceof InstrumentCodeLink code && code.isVisible()
                ? code.instrument().name() : "");
    }

    /** What an advisor reads of the window. */
    private static String told(String window) {
        return Stagehand.get().read(window, 1, 1, "");
    }

    @Test void aStoryAnotherWindowNamesIsOpenedAlsoWhileThereIsNoNewsWindow() throws Exception {
        List<NewsStory> stories = news().board().stories();
        // Old ones, so they are not open by chance.
        for (NewsStory story : List.of(stories.getLast(), stories.get(stories.size() - 2))) {
            for (PanelState panel : List.copyOf(desk.workspace().state().panels())) {
                if (panel.kind() == PanelKind.NEWS && story == stories.getLast()) desk.run(new WorkspaceCommand.ClosePanel(panel.panelId()));
            }
            desk.run(new WorkspaceCommand.OpenNewsArticle(story.lead().id()));
            await("the story is open", () -> onFx(() -> DemoDesk.control("news", StoriesView.class).flatMap(StoriesView::chosen)
                    .filter(chosen -> chosen.id().equals(story.id())).isPresent()));
        }
    }

    /** The headlines are on screen and an advisor is asked what they say: it answers with these and asks no source for them. */
    @Test void anAdvisorReadsWhatTheWindowShows() throws Exception {
        onFx(() -> {
            view().set(new NewsSettings(Scope.IMPORTANT));
            return null;
        });
        await("the list", () -> NewsBench.rows(view()).size() > 5);
        Instant read = news().board().readAt();
        // The window says at each invented headline that it is one, the answer says it once.
        List<String> headlines = NewsBench.rows(view()).stream().filter(row -> !row.startsWith("[")).limit(60).map(row -> row.replaceFirst("^Demo: ", "")).toList();
        String told = desk.call("data_news", Map.of("limit", 60));
        assertTrue(told.contains("Das Nachrichtenfenster ") && told.contains("Auswahl: Wichtiges") && told.contains("erfunden"), told);
        List<String> rows = told.lines().filter(line -> line.matches("\\d+\\. \\[.*")).toList();
        assertEquals(headlines.size(), rows.size(), told);
        for (int i = 0; i < rows.size(); i++) assertTrue(rows.get(i).contains(" | " + headlines.get(i)), headlines.get(i) + " is not told in " + rows.get(i));

        // And the article behind the first one, by the short name it was told with.
        String article = desk.call("data_article", Map.of("id", rows.getFirst().replaceAll("^\\d+\\. \\[(\\w+)].*", "$1")));
        assertTrue(article.contains(headlines.getFirst()) && article.contains("Gemeldet:"), article);
        assertEquals(read, news().board().readAt(), "a question is no reason to ask the sources");
    }

    @Test void aSourceTheUserSetsUpElsewhereIsReadWithoutAClickHere() throws Exception {
        AtomicInteger told = new AtomicInteger();
        try (var changes = news().onChange(told::incrementAndGet)) {
            MarketIntel.get().sourcesChanged();
            await("every source is read again", () -> told.get() > 0 && !news().board().loading());
        }
    }

    @Test void aSecurityIsFollowedFromItsMenuWithTheNameOfTheShareBehindAWarrant() throws Exception {
        Instrument call = desk.instrument("DEMO-OC1");
        FollowActions following = desk.services().find(FollowActions.class).orElseThrow();
        onFx(() -> {
            desk.services().find(InstrumentActions.class).orElseThrow().items(new InstrumentActions.Target(call, null, null, PanelKind.WATCHLIST, desk.stage().getScene().getRoot()))
                    .stream().filter(item -> "Thema verfolgen …".equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        await("the strip", () -> onFx(() -> following.showing() != null));
        String topic = onFx(() -> ((TextField) following.showing().lookup("#follow-what")).getText());
        assertEquals("Demo Chemie", topic, "nobody writes about a warrant");
        onFx(() -> {
            ((ButtonBase) following.showing().lookup("#follow-go")).fire();
            return null;
        });
        await("the topic in the window", () -> onFx(() -> view().lookup("#news-scope") instanceof MenuButton scope && scope.getText().equals(topic)));
        await("its news", () -> {
            List<String> rows = NewsBench.rows(view());
            return rows.size() > 1 && rows.stream().skip(1).allMatch(row -> row.contains(topic));
        });
    }

    @Test void theMenuLeadsToTheWindowThatSaysWhichSourceDelivers() throws Exception {
        onFx(() -> {
            Menu sources = view().options().stream().filter(Menu.class::isInstance).map(Menu.class::cast).filter(menu -> menu.getText().equals("Quellen")).findFirst().orElseThrow();
            assertEquals(List.of("Datenquellen öffnen", "Feeds wählen …"), sources.getItems().stream().limit(2).map(MenuItem::getText).toList());
            sources.getItems().getFirst().fire();
            return null;
        });
        await("the window is open", () -> onFx(() -> desk.workspace().state().panels().stream().anyMatch(panel -> panel.kind() == PanelKind.DATA_SOURCES)));
        assertTrue(onFx(() -> DemoDesk.control("news", StoriesView.class).isPresent()), "the news stay where they were");
    }
}
