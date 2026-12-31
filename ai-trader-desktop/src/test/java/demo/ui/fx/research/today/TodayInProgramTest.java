package demo.ui.fx.research.today;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.today.TodayLine;
import com.aresstack.aitrader.application.today.TodayOverview;
import com.aresstack.aitrader.application.today.cards.AlertsCard;
import com.aresstack.aitrader.application.today.cards.DepotCard;
import com.aresstack.aitrader.application.today.cards.EventsCard;
import com.aresstack.aitrader.application.today.cards.IdeasCard;
import com.aresstack.aitrader.application.today.cards.MarketsCard;
import com.aresstack.aitrader.application.today.cards.MoversCard;
import com.aresstack.aitrader.application.today.cards.NewsCard;
import com.aresstack.aitrader.application.today.cards.PullbacksCard;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.PerspectiveTemplates;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.present.Stagehand;
import demo.ui.fx.research.news.StoriesView;
import demo.ui.fx.ui.ChoiceMenu;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The start page in the whole program in demo mode, used the way somebody does who has just come home from work. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TodayInProgramTest {
    /** Tuesday, 16:00 in Frankfurt; both exchanges are open. */
    private static final String AFTERNOON = "2026-03-03T15:00:00Z";
    /** What the demo has something to tell for. Each card comes as soon as its service knows it, one later than the other. */
    private static final List<String> CARDS = List.of(MarketsCard.KEY, DepotCard.KEY, DepotCard.PRACTICE, MoversCard.KEY, EventsCard.KEY, NewsCard.KEY,
            IdeasCard.KEY, PullbacksCard.KEY, AlertsCard.KEY);
    @TempDir static Path home;
    private static DemoDesk desk;

    @BeforeAll static void open() throws Exception {
        System.setProperty("aitrader.speech", "off");
        desk = DemoDesk.start(home, AFTERNOON);
        // The ideas come last: the program goes through all shares for them, more than once.
        await("the page is filled", Duration.ofMinutes(3), () -> onFx(() -> filled(page())));
        await("every card is there", () -> onFx(() -> filled(page()) && keys().containsAll(CARDS)));
    }

    @AfterAll static void close() throws Exception {
        if (desk != null) desk.close();
    }

    /** Each test begins with the page alone. */
    @AfterEach void tidy() throws Exception {
        FxWorkspace workspace = workspace();
        for (PanelState panel : List.copyOf(workspace.state().panels())) {
            if (panel.kind() != PanelKind.TODAY && workspace.state().inCenter(panel.panelId())) workspace.execute(new WorkspaceCommand.ClosePanel(panel.panelId()));
            else if (panel.kind() != PanelKind.TODAY) workspace.execute(new WorkspaceCommand.ShowTool(panel.panelId(), false));
        }
        await("only the page is left", () -> workspace().state().panels().stream().filter(panel -> workspace().state().inCenter(panel.panelId())).count() == 1);
    }

    private static FxWorkspace workspace() {
        return desk.perspectives().active();
    }

    private static TodayPage page() {
        return (TodayPage) desk.stage().getScene().getRoot().lookup(".today");
    }

    private static boolean filled(TodayPage page) {
        if (page == null || page.frames().size() < 6) return false;
        return page.frames().stream().noneMatch(card -> card.shown().loading() || !card.shown().content().visible())
                && card(page, DepotCard.KEY).shown().content().head() != null;
    }

    private static List<String> keys() {
        return page().frames().stream().map(CardFrame::key).toList();
    }

    private static CardFrame card(TodayPage page, String key) {
        return page.frames().stream().filter(card -> card.key().equals(key)).findFirst().orElseThrow(() -> new AssertionError(key + " fehlt"));
    }

    private static CardFrame card(String key) {
        return card(page(), key);
    }

    private static List<TodayLine> lines(String key) throws Exception {
        return onFx(() -> card(key).shown().content().lines());
    }

    /** What a real click does. */
    private static void click(Node node) throws Exception {
        onFx(() -> {
            Event.fireEvent(node, new MouseEvent(MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5, MouseButton.PRIMARY, 1, false, false, false, false, false, false, false, true, false, true, null));
            return null;
        });
    }

    private static void clickTitle(String key) throws Exception {
        click(onFx(() -> card(key).lookup(".card-title")));
    }

    private static void clickLine(String key, String line) throws Exception {
        click(onFx(() -> page().place(card(key), line).orElseThrow()));
    }

    /** Chooses one of the lines that stand there and clicks it at once: a moment later something newer may have taken its place. */
    private static TodayLine clickFirst(String key, Predicate<TodayLine> wanted) throws Exception {
        return onFx(() -> {
            TodayLine line = card(key).shown().content().lines().stream().filter(wanted).findFirst().orElseThrow(() -> new AssertionError("no such line in " + key));
            clickLine(key, line.key());
            return line;
        });
    }

    private static boolean open(PanelKind kind) {
        WorkspaceState state = workspace().state();
        return state.panelOfKind(kind).filter(panel -> state.inCenter(panel.panelId()) || state.tools().isOpen(panel.panelId())).isPresent();
    }

    // ── What is there without a click ───────────────────────────

    @Test void theProgramOpensWithThePageAndEverythingOnItIsThere() throws Exception {
        assertEquals(PerspectiveTemplates.TODAY_ID, desk.perspectives().activeId());
        List<String> cards = onFx(TodayInProgramTest::keys);
        assertEquals(MarketsCard.KEY, cards.get(0));
        assertTrue(cards.containsAll(CARDS), cards.toString());
        assertEquals(10, lines(MarketsCard.KEY).size());
        assertTrue(lines(MarketsCard.KEY).stream().allMatch(line -> !line.value().isEmpty() && !line.change().isEmpty()), "every market has a price and a change");
        assertEquals(5, lines(EventsCard.KEY).size());
        // A large screen shows everything at once, a small one what counts most at this time of the day.
        for (int[] size : new int[][]{{1920, 1080}, {1366, 768}}) {
            List<String> wanted = size[0] == 1920 ? cards : List.of(MarketsCard.KEY, DepotCard.KEY, MoversCard.KEY, EventsCard.KEY);
            onFx(() -> {
                desk.stage().setWidth(size[0]);
                desk.stage().setHeight(size[1]);
                return null;
            });
            await("the page takes the new size", () -> onFx(() -> Math.abs(desk.stage().getScene().getWidth() - size[0]) < 40));
            desk.shot("today-" + size[0] + ".png");
            onFx(() -> {
                Bounds window = page().localToScene(page().getLayoutBounds());
                for (String card : wanted) {
                    CardFrame frame = card(card);
                    assertTrue(window.contains(frame.localToScene(frame.getLayoutBounds())), card + " is not wholly on a screen of " + size[0] + " × " + size[1]);
                }
                return null;
            });
        }
        onFx(() -> {
            desk.stage().setWidth(1500);
            desk.stage().setHeight(900);
            return null;
        });
    }

    // ── Where things lead ───────────────────────────────────────

    @Test void aLineLeadsToTheChartOfItsSecurityAndTheNextOneUsesTheSameChart() throws Exception {
        List<TodayLine> moving = lines(MoversCard.KEY);
        for (TodayLine line : moving.subList(0, 2)) {
            clickLine(MoversCard.KEY, line.key());
            await("the chart shows " + line.text(), () -> workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                    .anyMatch(panel -> workspace().state().selectionOf(panel.panelId()).filter(selection -> line.target().instrument().id().equals(selection.instrument().id())).isPresent()));
        }
        assertEquals(1, workspace().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART).count(), "charts are not piled up");
        desk.shot("today-with-chart.png");
    }

    @Test void aDateLeadsToExactlyThisDateInTheCalendar() throws Exception {
        TodayLine line = lines(EventsCard.KEY).get(2);
        clickLine(EventsCard.KEY, line.key());
        await("the calendar tells about " + line.text(), () -> shown("#events-detail .event-detail-title").equals(line.text()));
    }

    @Test void whatTheRulesSayAboutAPositionLeadsToItAmongTheIdeas() throws Exception {
        // The card fills by and by; what concerns the depot is not always among its first lines.
        await("something to sell in the demo", () -> lines(IdeasCard.KEY).stream().anyMatch(one -> one.key().equals("held")));
        TodayLine line = lines(IdeasCard.KEY).stream().filter(one -> one.key().equals("held")).findFirst().orElseThrow();
        clickLine(IdeasCard.KEY, line.key());
        String name = line.text().split(" und ")[0];
        await("the ideas tell about " + name, () -> shown("#idea-name").equals(name));
    }

    @Test void aFallenShareLeadsToItsFallWhateverTheWindowListed() throws Exception {
        workspace().execute(WorkspaceCommand.OpenPanel.of(PanelKind.PULLBACKS));
        await("the window can be used", () -> onFx(() -> DemoDesk.control("pullback-universe", ChoiceMenu.class).isPresent()));
        onFx(() -> {
            DemoDesk.control("pullback-universe", ChoiceMenu.class).orElseThrow().getItems().stream().map(MenuItem.class::cast).filter(item -> "Deutschland".equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
        workspace().execute(new WorkspaceCommand.ClosePanel(workspace().state().panelOfKind(PanelKind.PULLBACKS).orElseThrow().panelId()));
        TodayLine fallen = lines(PullbacksCard.KEY).getFirst();
        clickLine(PullbacksCard.KEY, fallen.key());
        await(fallen.text() + " is explained", () -> onFx(() -> DemoDesk.control("pullback-name", Label.class).map(Label::getText).orElse("").equals(fallen.text())));
    }

    @Test void aHeadlineAndAnAlarmLeadToTheirRows() throws Exception {
        // With the chart of another security in front, the news window would show the news of that one only.
        TodayLine other = clickFirst(MoversCard.KEY, line -> true);
        await("the chart is open", () -> open(PanelKind.CHART));
        TodayLine news = clickFirst(NewsCard.KEY, line -> !other.target().instrument().equals(line.target().instrument()));
        await("opened for reading: " + news.text(), () -> reading(news.key()));
        TodayLine alarm = lines(AlertsCard.KEY).getFirst();
        clickLine(AlertsCard.KEY, alarm.key());
        await("chosen in its window: " + alarm.text(), () -> chosen("alerts").contains(alarm.text()));
    }

    /** Whether the news window has this report open; it may stand beside its list or in its place. */
    private static boolean reading(String report) throws Exception {
        return onFx(() -> DemoDesk.control("news", StoriesView.class).flatMap(StoriesView::chosen)
                .filter(story -> story.reports().stream().anyMatch(one -> one.id().equals(report))).isPresent());
    }

    /** The row that is selected in a window; empty while there is none. */
    private static String chosen(String window) {
        try {
            return Stagehand.get().selected(window, "").orElse("");
        } catch (RuntimeException notOpenYet) {
            return "";
        }
    }

    private static String shown(String label) throws Exception {
        return onFx(() -> desk.stage().getScene().lookup(label) instanceof Label found && found.isVisible() ? found.getText() : "");
    }

    @Test void theTitleOfACardLeadsToTheWindowWithTheWholeOfIt() throws Exception {
        clickTitle(EventsCard.KEY);
        await("the calendar is open", () -> open(PanelKind.EVENT_CALENDAR));
        clickTitle(NewsCard.KEY);
        await("the news are open", () -> open(PanelKind.NEWS));
        clickTitle(MarketsCard.KEY);
        await("the market overview is open", () -> open(PanelKind.INDICES));
    }

    @Test void realDepotAndPracticeAccountAreNeverMixedUp() throws Exception {
        String bank = desk.account().portfolio(TradingFixtures.ACCOUNT).positions().get(0).instrumentId();
        TodayLine before = onFx(() -> card(DepotCard.KEY).shown().content().head());
        clickTitle(DepotCard.PRACTICE);
        await("the depot window shows the practice account", () -> onFx(() -> desk.context().accountOverview().practising() && open(PanelKind.PORTFOLIO)));
        // The card of the real depot keeps telling the real one.
        desk.services().find(TodayOverview.class).orElseThrow().refresh();
        await("the depot is read again", () -> onFx(() -> !card(DepotCard.KEY).shown().loading()));
        TodayLine meanwhile = onFx(() -> card(DepotCard.KEY).shown().content().head());
        assertEquals(before.value(), meanwhile.value());
        assertFalse(bank.isEmpty());
        assertEquals("Spielgeld", onFx(() -> card(DepotCard.PRACTICE).shown().content().head().text()));
        clickTitle(DepotCard.KEY);
        await("the depot window shows the real one", () -> onFx(() -> !desk.context().accountOverview().practising()));
        assertFalse(PracticeAccounts.isPractice(desk.context().accountOverview().selectedProperty().get()));
    }

    // ── What the user arranges ──────────────────────────────────

    @Test void aCardIsHiddenAndComesBackAndIsMoved() throws Exception {
        choose(card(NewsCard.KEY), "Ausblenden");
        await("the card is gone", () -> onFx(() -> page().frames().stream().noneMatch(card -> card.key().equals(NewsCard.KEY))));
        TodayOverview overview = desk.services().find(TodayOverview.class).orElseThrow();
        assertEquals(List.of(NewsCard.KEY), overview.page().hidden().stream().map(TodayOverview.Hidden::key).toList());
        overview.show(NewsCard.KEY);
        await("the card is back", () -> onFx(() -> page().frames().stream().anyMatch(card -> card.key().equals(NewsCard.KEY))));
        String second = onFx(() -> page().frames().get(2).key());
        choose(card(second), "Nach vorn");
        await("it stands first", () -> onFx(() -> page().frames().get(1).key().equals(second)));
        assertTrue(overview.page().ownOrder());
        overview.byTimeOfDay();
        await("the time of day decides again", () -> onFx(() -> page().frames().get(2).key().equals(second)));
    }

    private static void choose(CardFrame card, String item) throws Exception {
        onFx(() -> {
            MenuItem found = page().offers(card).stream().filter(entry -> item.equals(entry.getText())).findFirst().orElseThrow();
            found.fire();
            return null;
        });
    }

    // ── The advisors ────────────────────────────────────────────

    @Test void anAdvisorReadsThePageAndPointsAtACard() throws Exception {
        String text = desk.call("today_read", Map.of());
        for (String word : List.of("Dienstag, 3. März", "Xetra ist geöffnet bis 17:30 Uhr", "Märkte:", "Mein Depot:", "Übungskonto:\n- heute: Spielgeld", "Nachrichten für mich:")) {
            assertTrue(text.contains(word), word + " fehlt in:\n" + text);
        }
        for (String target : List.of("Heute", "Märkte", "Übungskonto", "movers", "Offene Orders", "events")) {
            assertTrue(Stagehand.get().missing("today", target).isEmpty(), target + " cannot be pointed at");
            Stagehand.get().point("today", target, "");
        }
        desk.shot("today-named.png");
    }
}
