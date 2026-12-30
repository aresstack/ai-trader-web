package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.theme.ThemeManager;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** Market depth window with a synthetic feed: snapshot, shorter side, feed loss. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class MarketDepthPanelInteractionTest {
    @Test void showsBothSidesAndDiscardsLinesOnFeedLoss() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        Instrument instrument = new Instrument("SYNTH", "Synthetic AG", "TEST", "EUR");
        Listing listing = new Listing(new ListingId("SYNTH.TEST"), "SYNTH", "TEST", "Testbörse", "EUR", null);
        AtomicReference<Consumer<MarketDepthUpdate>> updates = new AtomicReference<>();
        AtomicReference<Consumer<Throwable>> errors = new AtomicReference<>();
        CountDownLatch subscribed = new CountDownLatch(1);
        MarketDataPort port = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribeDepth(Listing value, int levels, Consumer<MarketDepthUpdate> onUpdate,
                                                         Consumer<Throwable> onError) {
                updates.set(onUpdate);
                errors.set(onError);
                subscribed.countDown();
                return () -> { };
            }
        };
        InstrumentSearchPort search = query -> List.of();
        MarketOverview overview = new MarketOverview(search, value -> List.of(listing), null, port, List::of);
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        ConnectionController[] connection = new ConnectionController[1];
        MarketDepthPanel[] panel = new MarketDepthPanel[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                connection[0].connect();
                return null;
            });
            for (int i = 0; i < 50 && onFx(() -> connection[0].state()) != ConnectionController.State.CONNECTED; i++) {
                Thread.sleep(50);
            }
            onFx(() -> {
                DesktopContext context = new DesktopContext(overview, null, null, null, null, connection[0], null,
                        Runnable::run);
                panel[0] = new MarketDepthPanel(new PanelState("depth-1", PanelKind.DEPTH, null, null, 0, 0, false), context, null);
                stage[0] = new Stage();
                StackPane root = new StackPane(panel[0].node());
                Scene scene = new Scene(root, 760, 300);
                ThemeManager.get().style(scene);
                stage[0].setScene(scene);
                stage[0].show();
                panel[0].selectionChanged(new Selection(instrument, listing));
                return null;
            });
            assertTrue(subscribed.await(5, TimeUnit.SECONDS));
            Instant now = Instant.parse("2026-01-05T09:30:00Z");
            updates.get().accept(new MarketDepthUpdate.Snapshot(List.of(
                    bid("25.10", "1200", now), bid("25.12", "300", now), BookEntry.unpriced(BookSide.BID, new BigDecimal("150")),
                    bid("25.08", "2500", now)),
                    List.of(ask("25.16", "800", now), ask("25.15", "450", now)), "realtime", now));
            TableView<?> table = onFx(() -> (TableView<?>) panel[0].node().lookup("#market-depth"));
            waitFor(() -> table.getItems().size() == 4);
            onFx(() -> {
                UiPreview.write(panel[0].node(), "market-depth.png");
                return null;
            });
            errors.get().accept(new IllegalStateException("Feed verloren"));
            waitFor(table.getItems()::isEmpty);
            onFx(() -> {
                panel[0].close();
                stage[0].close();
                connection[0].close();
                return null;
            });
        } finally {
            Platform.exit();
        }
    }

    private static BookEntry bid(String price, String size, Instant time) {
        return BookEntry.priced(BookSide.BID, new BigDecimal(price), new BigDecimal(size)).at(time);
    }

    private static BookEntry ask(String price, String size, Instant time) {
        return BookEntry.priced(BookSide.ASK, new BigDecimal(price), new BigDecimal(size)).at(time);
    }

    private static void waitFor(java.util.function.BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (onFx(condition::getAsBoolean)) return;
            Thread.sleep(30);
        }
        fail("Condition not reached.");
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(5, TimeUnit.SECONDS);
    }
}
