package demo.ui.fx.research.news;

import com.aresstack.aitrader.adapter.demo.app.DemoSubscriptionFeeds;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.application.subscriptions.SubscriptionTools;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The window of the news subscriptions on invented feeds: the user's and an advisor's orders stand in one list,
 * an advisor's new order appears by itself, a refused address is told and stored nowhere, and cancelling works.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SubscriptionsViewTest {
    @Test void listsOrdersFollowsAnAdvisorAndCancels() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        NewsSubscriptions subscriptions = new NewsSubscriptions(null, null, new DemoSubscriptionFeeds(), Clock.systemUTC(), Duration.ofMinutes(30));
        subscriptions.subscribeFeed(DemoSubscriptionFeeds.WORLD, "Demo-Weltnachrichten", "Überblick über das Weltgeschehen", NewsSubscription.USER);
        SubscriptionsView[] view = new SubscriptionsView[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                view[0] = new SubscriptionsView(subscriptions);
                stage[0] = new Stage();
                Scene scene = new Scene(view[0], 900, 460);
                scene.getStylesheets().setAll(demo.ui.fx.AiTraderApplication.class.getResource("/demo/ui/fx/aitrader.css").toExternalForm(),
                        demo.ui.fx.AiTraderApplication.class.getResource("/demo/ui/fx/theme-dark.css").toExternalForm());
                stage[0].setScene(scene);
                stage[0].show();
                return null;
            });
            onFx(() -> {
                assertEquals(1, table(view[0]).getItems().size());
                assertEquals(4, headlines(view[0]).getItems().size());
                assertFalse(cancel(view[0]).isDisabled());
                return null;
            });

            // An advisor orders through its tool, on its own thread: the window follows without being asked.
            DeskToolbox toolbox = new DeskToolbox();
            SubscriptionTools.register(toolbox, subscriptions);
            String made = ((com.aresstack.aitrader.application.tools.DeskToolResult.Text) toolbox.find("news_subscribe").orElseThrow().handler()
                    .call(Map.of("search", "Zölle Halbleiter", "language", "de",
                            "purpose", "Du hältst Chipwerte; neue Zölle träfen sie zuerst.", "advisor", "politik"))).text();
            assertTrue(made.startsWith("Abonniert"), made);
            await(() -> table(view[0]).getItems().size() == 2);
            onFx(() -> {
                NewsSubscription second = table(view[0]).getItems().get(1);
                assertEquals("Berater Politik", second.createdBy());
                assertEquals("Du hältst Chipwerte; neue Zölle träfen sie zuerst.", second.purpose());
                table(view[0]).getSelectionModel().select(second);
                return null;
            });
            onFx(() -> {
                assertTrue(headlines(view[0]).getItems().get(0).title().contains("Zölle Halbleiter"));
                view[0].getScene().getRoot().applyCss();
                view[0].getScene().getRoot().layout();
                UiPreview.write(view[0], "news-subscriptions.png");
                return null;
            });

            // The user orders an address that gives no feed: told in the status line, nothing stored.
            onFx(() -> { view[0].subscribe(false, "https://nothing.example.test/feed", "", "", "", "", ""); return null; });
            await(() -> status(view[0]).startsWith("Nicht abonniert"));
            assertEquals(2, subscriptions.list().size());
            onFx(() -> { view[0].subscribe(false, "https://feeds.demo.invalid/politik.xml", "", "", "", "Politik", ""); return null; });
            await(() -> table(view[0]).getItems().size() == 3);

            // The user cancels whatever he likes, the advisor's order included.
            onFx(() -> { view[0].unsubscribe("abo-2"); return null; });
            await(() -> table(view[0]).getItems().size() == 2);
            onFx(() -> {
                assertTrue(table(view[0]).getItems().stream().noneMatch(subscription -> subscription.id().equals("abo-2")));
                view[0].close();
                stage[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    @SuppressWarnings("unchecked")
    private static TableView<NewsSubscription> table(SubscriptionsView view) {
        return (TableView<NewsSubscription>) view.lookup("#subscription-table");
    }

    @SuppressWarnings("unchecked")
    private static TableView<ExternalNewsItem> headlines(SubscriptionsView view) {
        return (TableView<ExternalNewsItem>) view.lookup("#subscription-headlines");
    }

    private static Button cancel(SubscriptionsView view) {
        return (Button) view.lookup("#subscription-cancel");
    }

    private static String status(SubscriptionsView view) {
        return ((Label) view.lookup("#subscription-status")).getText();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            if (onFx(condition)) return;
            Thread.sleep(50);
        }
        fail("Bedingung nicht erreicht");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(8, TimeUnit.SECONDS);
    }
}
