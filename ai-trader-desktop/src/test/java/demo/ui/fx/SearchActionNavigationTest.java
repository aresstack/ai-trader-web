package demo.ui.fx;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.window.DockPane;
import demo.ui.fx.window.WindowManager;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class SearchActionNavigationTest {
    @TempDir Path home;

    @Test
    void opensOrderAndAddsWatchlistEntryFromSearchHit() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        // Keep the user's real watchlist untouched.
        System.setProperty("aitrader.home", home.toString());
        Instrument first = new Instrument("FIRST", "Synthetic fund", "", "");
        Instrument selected = new Instrument("INDEX", "Synthetic index", "IX", "", "", "IDX123", null,
                List.of("IX"), "SIX", "Index");
        Listing listing = new Listing(new ListingId("INDEX.IX"), "INDEX", "IX", "Index exchange", "EUR", null);
        AtomicInteger searches = new AtomicInteger();
        MarketOverview overview = new MarketOverview(new com.aresstack.aitrader.application.port.InstrumentSearchPort() {
            @Override public List<Instrument> search(String query) { return find(query).instruments(); }
            @Override public InstrumentSearchResult find(String query) {
                searches.incrementAndGet();
                return new InstrumentSearchResult(List.of(first, selected), 3, List.of("MISSING"), 0);
            }
        }, instrument -> instrument.equals(selected) ? List.of(listing) : List.of(),
                null, value -> null, List::of);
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
                stage[0].setScene(new Scene(dock[0], 1400, 900));
                stage[0].show();
                windows[0].setDockPane(dock[0]);
                windows[0].setErrorHandler(new FxErrorHandler(stage[0]));
                windows[0].openSearch("index");
                return null;
            });
            awaitTrue(() -> ((TableView<?>) dock[0].lookup("#search-results")).getItems().size() == 2);
            String status = onFx(() -> searchStatus(dock[0]));
            assertTrue(status.contains("1 Treffer ohne verfügbare Instrumentdetails"), status);

            onFx(() -> { clickAction(dock[0], "📋", 1); return null; });
            awaitTrue(() -> {
                ComboBox<?> listings = (ComboBox<?>) dock[0].lookup("#order-listings");
                return listings != null && listing.equals(listings.getValue());
            });
            onFx(() -> {
                assertSame(selected, ((ComboBox<?>) dock[0].lookup("#order-instruments")).getValue());
                return null;
            });

            onFx(() -> { clickAction(dock[0], "☆", 1); return null; });
            awaitTrue(() -> {
                TableView<?> entries = (TableView<?>) dock[0].lookup("#watchlist-entries");
                return entries != null && entries.getItems().size() == 1;
            });
            awaitTrue(() -> Files.exists(home.resolve("watchlists.xml"))
                    && Files.readString(home.resolve("watchlists.xml")).contains("INDEX.IX"));
            assertEquals(1, searches.get());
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

    private static String searchStatus(Node root) {
        return root.lookupAll(".label").stream().map(Label.class::cast).map(Label::getText)
                .filter(text -> text != null && text.contains("Ergebnis")).findFirst().orElse("");
    }

    private static void clickAction(Node root, String icon, int rowIndex) {
        Label action = root.lookupAll(".table-action").stream().map(Label.class::cast)
                .filter(label -> icon.equals(label.getText()))
                .filter(label -> label.getParent() instanceof TableCell<?, ?> cell && cell.getIndex() == rowIndex)
                .findFirst().orElseThrow();
        action.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 0, 0, 0, 0, MouseButton.PRIMARY, 1,
                false, false, false, false, true, false, false, true, false, false, null));
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(50);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(10, TimeUnit.SECONDS);
        } catch (java.util.concurrent.TimeoutException timeout) {
            // Show what blocks the FX thread to diagnose sporadic stalls.
            Thread.getAllStackTraces().forEach((thread, stack) -> {
                if (thread.getName().contains("JavaFX Application")) {
                    System.err.println("Blocked " + thread.getName());
                    for (StackTraceElement element : stack) System.err.println("  at " + element);
                }
            });
            throw timeout;
        }
    }
}
