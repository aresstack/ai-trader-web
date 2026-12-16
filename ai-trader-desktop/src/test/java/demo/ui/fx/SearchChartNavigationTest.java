package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.WindowManager;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SearchChartNavigationTest {
    @Test
    void opensChartForSelectedSearchHitWithoutSearchingAgain() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instrument first = new Instrument("FIRST", "Synthetic fund", "", "");
        Instrument selected = new Instrument("INDEX", "Synthetic index", "IX", "", "", "IDX123", null, List.of("IX"));
        Listing listing = new Listing(new ListingId("INDEX.IX"), "INDEX", "IX", "Index exchange", "EUR", null);
        CountDownLatch found = new CountDownLatch(1);
        CountDownLatch subscribed = new CountDownLatch(1);
        AtomicReference<Listing> requested = new AtomicReference<>();
        java.util.concurrent.atomic.AtomicInteger searches = new java.util.concurrent.atomic.AtomicInteger();
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing value, HistoryRequest request) {
                throw new UnsupportedOperationException();
            }
            @Override public Subscription subscribe(Listing value, HistoryRequest request,
                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                requested.set(value);
                subscribed.countDown();
                return () -> {};
            }
        };
        MarketOverview overview = new MarketOverview(query -> {
            searches.incrementAndGet();
            return List.of(first, selected);
        }, instrument -> instrument.equals(selected) ? List.of(listing) : List.of(),
                history, value -> null, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() {}
            @Override public boolean isConnected() { return false; }
            @Override public void close() {}
        };
        Stage[] stage = new Stage[1];
        DockPane[] dock = new DockPane[1];
        WindowManager[] windows = new WindowManager[1];
        ConnectionController[] connection = new ConnectionController[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                windows[0] = new WindowManager(new DesktopViews(overview, null, null, connection[0], null));
                stage[0] = new Stage();
                dock[0] = new DockPane();
                stage[0].setScene(new Scene(dock[0], 1200, 800));
                stage[0].show();
                windows[0].setDockPane(dock[0]);
                windows[0].setErrorHandler(new FxErrorHandler(stage[0]));
                windows[0].openSearch("index");
                TableView<?> table = (TableView<?>) dock[0].lookup("#search-results");
                assertNotNull(table);
                table.getItems().addListener((javafx.collections.ListChangeListener<Object>) change -> {
                    if (table.getItems().size() == 2) found.countDown();
                });
                if (table.getItems().size() == 2) found.countDown();
                return null;
            });
            assertTrue(found.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                TableView<?> table = (TableView<?>) dock[0].lookup("#search-results");
                table.getSelectionModel().select(1);
                table.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER,
                        false, false, false, false));
                return null;
            });
            assertTrue(subscribed.await(5, TimeUnit.SECONDS));
            onFx(() -> {
                assertSame(selected, ((ComboBox<?>) dock[0].lookup("#chart-instruments")).getValue());
                assertEquals(listing, requested.get());
                assertEquals(1, searches.get());
                return null;
            });
        } finally {
            onFx(() -> {
                if (windows[0] != null) windows[0].closeAll();
                if (connection[0] != null) connection[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
            Platform.exit();
        }
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
