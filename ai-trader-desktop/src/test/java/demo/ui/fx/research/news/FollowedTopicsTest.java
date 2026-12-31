package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.SubscriptionTools;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.workspace.PanelSettings.NewsSettings;
import demo.ui.fx.ui.SearchField;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static demo.ui.fx.research.news.NewsBench.assertContains;
import static demo.ui.fx.research.news.NewsBench.await;
import static demo.ui.fx.research.news.NewsBench.onFx;
import static demo.ui.fx.research.news.NewsBench.rows;
import static demo.ui.fx.research.news.NewsBench.status;
import static demo.ui.fx.research.news.NewsBench.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Following topics in the news window, as a user does it. All companies, publishers, feeds and headlines are invented. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class FollowedTopicsTest {
    private static final String OUTLOOK = "Mustermotoren hebt Prognose an", BLATT = "https://blatt.demo.invalid/feed.xml";

    private NewsBench bench;
    private StoriesView view;

    @BeforeEach void window() throws Exception {
        bench = new NewsBench(Instant.parse("2026-12-29T21:00:00Z"));
        bench.headline("n1", OUTLOOK, Duration.ofMinutes(30), NewsBench.MOTOREN);
        bench.feeds.put(BLATT, List.of("Handelsstreit beigelegt", "Notenbank tagt in Musterstadt", "Hafen wieder offen"));
        bench.connected = true;
        view = bench.open(1300, 700);
        onFx(() -> {
            bench.connection.connect();
            return null;
        });
        await("the news of the broker", () -> rows(view).contains(OUTLOOK));
    }

    @AfterEach void close() throws Exception {
        bench.close();
    }

    @Test void whatWasSearchedIsFollowedAndItsNewsAreThereAtOnce() throws Exception {
        onFx(() -> {
            search().setText("Zinsen");
            return null;
        });
        press("#news-follow");
        assertEquals("Zinsen", onFx(() -> what().getText()));
        press(strip(), "#follow-go");

        rowsCome("[Heute]", "Umfrage zu Zinsen", "Zinsen im Rückblick");
        assertEquals("Zinsen", chosen());
        assertEquals("", onFx(() -> search().getText()), "what the words found before does not hide the topic");
        assertNull(onFx(bench.following::showing), "the strip has done its work");
        assertContains(status(view), "2 Meldungen");
        assertEquals(List.of("Zinsen"), bench.orders.list().stream().map(NewsSubscription::label).toList());
        assertTrue(bench.orders.list().getFirst().byUser());

        // What is new stands behind the name, until the user has seen it.
        assertContains(String.join("\n", entries()), "Zinsen  ·  2 neu");
        choose("Alles");
        await("everything", () -> rows(view).contains(OUTLOOK) && rows(view).contains("Umfrage zu Zinsen"));
    }

    @Test void aStoryNamesItsTopicWhichIsCancelledWhereItIsChosen() throws Exception {
        press("#news-topic");
        assertEquals("Mustermotoren", onFx(() -> what().getText()));
        press(strip(), "#follow-go");
        rowsCome("[Heute]", "Umfrage zu Mustermotoren", "Mustermotoren im Rückblick");
        assertEquals("Mustermotoren", chosen());

        chooseLater("„Mustermotoren“ abbestellen …");
        answer("Abbrechen");
        assertEquals(1, bench.orders.list().size(), "the user thought better of it");

        chooseLater("„Mustermotoren“ abbestellen …");
        answer("Abbestellen");
        await("the topic is gone", () -> chosen().equals("Wichtiges"));
        assertTrue(bench.orders.list().isEmpty());
        assertEquals("„Mustermotoren“ ist abbestellt", status(view));
        await("its news went with it", () -> rows(view).stream().noneMatch(row -> row.contains("Umfrage")));
        assertFalse(entries().stream().anyMatch(entry -> entry.contains("abbestellen")), "there is nothing left to cancel");
    }

    @Test void anAddressThatIsNoFeedIsRefusedAndTheNextOneIsRead() throws Exception {
        press("#news-follow");
        type("http://blatt.demo.invalid/startseite");
        assertTrue(onFx(() -> strip().lookup("#follow-engine").isDisabled() && strip().lookup("#follow-edition").isDisabled()), "an address is not searched for");
        press(strip(), "#follow-go");
        await("the refusal", () -> onFx(() -> message().equals("Der Feed ist nicht lesbar.")));
        assertEquals("http://blatt.demo.invalid/startseite", onFx(() -> what().getText()), "what was typed in can be corrected");
        assertTrue(bench.orders.list().isEmpty());

        type("blatt.demo.invalid/feed.xml");
        assertEquals("", onFx(this::message));
        press(strip(), "#follow-go");
        rowsCome("[Heute]", "Handelsstreit beigelegt", "Notenbank tagt in Musterstadt", "Hafen wieder offen");
        assertEquals(BLATT, bench.orders.list().getFirst().address(), "read over a secure connection");
        assertEquals("blatt.demo.invalid", chosen());
    }

    @Test void aWebPageIsFollowedThroughItsFeedWhichAlsoGivesTheTopicItsName() throws Exception {
        press("#news-follow");
        type("www.blatt.demo.invalid");
        press(strip(), "#follow-go");
        rowsCome("[Heute]", "Handelsstreit beigelegt", "Notenbank tagt in Musterstadt", "Hafen wieder offen");
        assertEquals("Beispielblatt", chosen());
        assertEquals(BLATT, bench.orders.list().getFirst().address());
    }

    @Test void aProposedFeedIsOneClickAwayAndNotOfferedTwice() throws Exception {
        press("#news-follow");
        onFx(() -> {
            suggestion().fire();
            return null;
        });
        await("the feed", () -> chosen().equals("Beispielblatt") && rows(view).contains("Hafen wieder offen"));

        press("#news-follow");
        assertTrue(onFx(() -> suggestion().isDisable()), "it runs already");
        // Ordered again by its address it is simply shown.
        choose("Wichtiges");
        type(BLATT);
        press(strip(), "#follow-go");
        await("the feed that runs already", () -> chosen().equals("Beispielblatt"));
        assertEquals(1, bench.orders.list().size());
    }

    @Test void aSearchAsksTheChosenCountryAndSaysWhereThereIsNoneToChoose() throws Exception {
        press("#news-follow");
        type("Tariffs");
        onFx(() -> {
            item(strip().lookup("#follow-edition"), "USA").fire();
            return null;
        });
        press(strip(), "#follow-go");
        await("the topic", () -> chosen().equals("Tariffs"));
        assertEquals("https://suche.demo.invalid/land/US?q=Tariffs", bench.orders.list().getFirst().address());

        press("#news-follow");
        onFx(() -> {
            assertFalse(strip().lookup("#follow-edition").isDisabled());
            item(strip().lookup("#follow-engine"), "Weltsuche").fire();
            assertTrue(strip().lookup("#follow-edition").isDisabled(), "this one knows no countries");
            return null;
        });
    }

    @Test void whatAnAdvisorOrdersStandsThereByItselfAndSaysWhatItIsFor() throws Exception {
        DeskToolbox toolbox = new DeskToolbox();
        SubscriptionTools.register(toolbox, bench.orders);
        // On the thread of the advisor, while the user looks at something else.
        toolbox.find("news_subscribe").orElseThrow().handler().call(Map.of("search", "Zölle Halbleiter", "language", "de",
                "purpose", "Du hältst Chipwerte; neue Zölle träfen sie zuerst.", "advisor", "politik"));
        await("the order in the list", () -> entries().contains("Zölle Halbleiter  ·  2 neu"));
        assertEquals("Wichtiges", chosen(), "nobody changes what the user is reading");

        choose("Zölle Halbleiter  ·  2 neu");
        rowsCome("[Heute]", "Umfrage zu Zölle Halbleiter", "Zölle Halbleiter im Rückblick");
        String tip = onFx(() -> scope().getTooltip().getText());
        assertContains(tip, "Suche nach „Zölle Halbleiter“ bei Landessuche");
        assertContains(tip, "Wofür: Du hältst Chipwerte; neue Zölle träfen sie zuerst.");
        assertContains(tip, "Von Berater Politik seit 30. Dezember");
    }

    @Test void aTopicCancelledElsewhereLeavesTheOthersOnScreen() throws Exception {
        NewsSubscription rates = order("Zinsen"), paper = bench.orders.subscribeFeed(BLATT, "Beispielblatt", "", NewsSubscription.USER);
        show(NewsSettings.following(rates.origin()));
        rowsCome("[Heute]", "Umfrage zu Zinsen", "Zinsen im Rückblick");

        bench.orders.unsubscribe(rates.id(), NewsSubscription.USER);
        await("the others", () -> chosen().equals("Alle Abos"));
        assertEquals("„Zinsen“ ist abbestellt", status(view));
        rowsCome("[Heute]", "Handelsstreit beigelegt", "Notenbank tagt in Musterstadt", "Hafen wieder offen");

        bench.orders.unsubscribe(paper.id(), NewsSubscription.USER);
        await("no topic is left", () -> text(view).contains("Du verfolgst noch kein Thema."));
    }

    @Test void aTopicThatIsNotReadableAnyMoreSaysSoAndKeepsWhatItHad() throws Exception {
        NewsSubscription rates = order("Zinsen");
        show(NewsSettings.following(rates.origin()));
        rowsCome("[Heute]", "Umfrage zu Zinsen", "Zinsen im Rückblick");

        bench.feedFailure = "Der Verlag antwortet nicht.";
        bench.later = Duration.ofMinutes(5);
        onFx(() -> {
            view.refresh();
            return null;
        });
        await("the reason", () -> status(view).contains("Der Verlag antwortet nicht"));
        assertEquals(3, rows(view).size(), "nothing is taken away");

        bench.feedFailure = "";
        bench.later = Duration.ofMinutes(10);
        onFx(() -> {
            view.refresh();
            return null;
        });
        await("it is read again", () -> !status(view).contains("antwortet nicht") && status(view).contains("Stand 09:10"));
    }

    @Test void whoFollowsNothingYetIsOfferedToBeginThere() throws Exception {
        choose("Alle Abos");
        await("the offer", () -> text(view).contains("Du verfolgst noch kein Thema."));
        onFx(() -> {
            button(view, "Thema verfolgen").fire();
            return null;
        });
        assertEquals("", onFx(() -> what().getText()));
        assertTrue(onFx(() -> strip().lookup("#follow-go").isDisabled()), "there is nothing to follow yet");
    }

    @Test void theTopicIsKeptForTheNextStartAsLongAsItRuns() throws Exception {
        NewsSubscription rates = order("Zinsen");
        List<NewsSettings> kept = new CopyOnWriteArrayList<>();
        onFx(() -> {
            view.setOnSettings(kept::add);
            return null;
        });
        await("the new topic in the list", () -> entries().contains("Zinsen  ·  2 neu"));
        choose("Zinsen  ·  2 neu");
        assertEquals(List.of(NewsSettings.following(rates.origin())), kept);

        // A desk that was stored before its topic was cancelled.
        show(NewsSettings.following("abo/abo-9/1"));
        assertEquals("Alle Abos", chosen());
    }

    // --- The user's hands ------------------------------------------------------------------------

    private NewsSubscription order(String words) {
        return bench.orders.subscribeSearch("land", words, "de", "DE", "", "", NewsSubscription.USER);
    }

    private void show(NewsSettings settings) throws Exception {
        onFx(() -> {
            view.set(settings);
            return null;
        });
        bench.settle();
    }

    /** Waits for exactly these rows; when they do not come the failure shows what is there. */
    private void rowsCome(String... expected) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(60).toNanos();
        while (!rows(view).equals(List.of(expected)) && System.nanoTime() < end) Thread.sleep(30);
        assertEquals(List.of(expected), rows(view), () -> {
            try {
                return "the window says: " + text(view);
            } catch (Exception failure) {
                return failure.toString();
            }
        });
    }

    private SearchField search() {
        return (SearchField) view.lookup("#news-search");
    }

    private MenuButton scope() {
        return (MenuButton) view.lookup("#news-scope");
    }

    private String chosen() throws Exception {
        return onFx(() -> scope().getText());
    }

    /** What stands in the open list, without the dividers. */
    private List<String> entries() throws Exception {
        return onFx(() -> scope().getItems().stream().filter(item -> !(item instanceof SeparatorMenuItem)).map(MenuItem::getText).toList());
    }

    private static MenuItem item(javafx.scene.Node menu, String text) {
        return ((MenuButton) menu).getItems().stream().filter(item -> text.equals(item.getText())).findFirst()
                .orElseThrow(() -> new AssertionError("»" + text + "« is not in the list"));
    }

    private void choose(String entry) throws Exception {
        onFx(() -> {
            MenuItem item = item(scope(), entry);
            if (item instanceof RadioMenuItem one) one.setSelected(true);
            item.fire();
            return null;
        });
        bench.settle();
    }

    /** For an entry that opens a question: the answer to it comes from this thread. */
    private void chooseLater(String entry) {
        Platform.runLater(() -> item(scope(), entry).fire());
    }

    private void answer(String button) throws Exception {
        await("the question", () -> onFx(() -> question() != null));
        onFx(() -> {
            DialogPane pane = question();
            ButtonType type = pane.getButtonTypes().stream().filter(one -> one.getText().equals(button)).findFirst().orElseThrow();
            Platform.runLater(((Button) pane.lookupButton(type))::fire);
            return null;
        });
        await("the question is gone", () -> onFx(() -> question() == null));
    }

    private static DialogPane question() {
        return Window.getWindows().stream().filter(window -> window.isShowing() && window.getScene() != null).map(window -> window.getScene().getRoot().lookup(".dialog-pane"))
                .filter(DialogPane.class::isInstance).map(DialogPane.class::cast).findFirst().orElse(null);
    }

    private void press(String id) throws Exception {
        press(view, id);
    }

    private void press(javafx.scene.Parent part, String id) throws Exception {
        onFx(() -> {
            ((ButtonBase) part.lookup(id)).fire();
            return null;
        });
        bench.settle();
    }

    private static ButtonBase button(javafx.scene.Parent part, String text) {
        return part.lookupAll(".button").stream().filter(node -> node instanceof ButtonBase one && text.equals(one.getText()) && one.isVisible())
                .map(ButtonBase.class::cast).findFirst().orElseThrow();
    }

    private FollowInput strip() {
        return bench.following.showing();
    }

    private TextField what() {
        return (TextField) strip().lookup("#follow-what");
    }

    private String message() {
        return ((Label) strip().lookup("#follow-message")).getText();
    }

    private void type(String text) throws Exception {
        onFx(() -> {
            what().setText(text);
            return null;
        });
    }

    private MenuItem suggestion() {
        return ((MenuButton) strip().lookup("#follow-suggestions")).getItems().getFirst();
    }
}
