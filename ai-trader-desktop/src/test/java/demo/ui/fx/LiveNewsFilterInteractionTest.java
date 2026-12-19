package demo.ui.fx;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.NewsPeriod;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/** Two news views over the same synthetic snapshot keep independent filters. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class LiveNewsFilterInteractionTest {
    @Test void independentViewsUseDifferentFilters() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instant now = Instant.now();
        List<NewsHeadline> snapshot = List.of(
                new NewsHeadline("1", now, "Synthetic A", "dpa", List.of(), List.of("DE")),
                new NewsHeadline("2", now.minus(20, ChronoUnit.DAYS), "Synthetic B", "Reuters", List.of(), List.of("US")),
                new NewsHeadline("3", now.minus(1, ChronoUnit.HOURS), "Synthetic C", "", List.of(), List.of()));
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        ReadNewsArticle articles = new ReadNewsArticle(id -> "synthetic body");
        ConnectionController[] connection = new ConnectionController[1];
        LiveNewsView[] views = new LiveNewsView[2];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                views[0] = new LiveNewsView(new LiveNews(() -> snapshot), articles, connection[0]);
                views[1] = new LiveNewsView(new LiveNews(() -> snapshot), articles, connection[0]);
                stage[0] = new Stage();
                stage[0].setScene(new Scene(new HBox(views[0], views[1]), 1000, 500));
                stage[0].show();
                connection[0].connect();
                return null;
            });
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline
                    && onFx(() -> views[0].selection() == null || views[1].selection() == null
                    || views[0].selection().coverage().total() < 3 || views[1].selection().coverage().total() < 3)) {
                Thread.sleep(50);
            }
            onFx(() -> {
                views[0].setFilters(new LiveNewsView.FilterSettings(NewsPeriod.ONE_WEEK, Set.of(), Set.of()));
                views[1].setFilters(new LiveNewsView.FilterSettings(NewsPeriod.ALL, Set.of(), Set.of("US", "")));
                assertEquals(2, table(views[0]).getItems().size());
                assertEquals(2, table(views[1]).getItems().size());
                assertFalse(views[0].selection().periodExceedsCoverage());
                views[1].setFilters(new LiveNewsView.FilterSettings(NewsPeriod.TODAY, Set.of("Reuters"), Set.of()));
                assertTrue(table(views[1]).getItems().isEmpty());
                assertEquals("Keine Treffer für die gewählten Filter", ((Label) table(views[1]).getPlaceholder()).getText());
                assertEquals(2, table(views[0]).getItems().size(), "other view keeps its filter");
                views[0].close();
                views[1].close();
                stage[0].close();
                connection[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    @SuppressWarnings("unchecked")
    private static TableView<NewsHeadline> table(LiveNewsView view) {
        return (TableView<NewsHeadline>) view.lookup("#news-table");
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
