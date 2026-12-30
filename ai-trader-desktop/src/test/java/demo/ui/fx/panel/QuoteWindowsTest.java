package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.ui.RangeBar;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.ui.TableColumns;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/** The quote window and the comparison of the exchanges with an invented market: what stays, what is said, what fits. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class QuoteWindowsTest {
    private static final Instrument DEMO = new Instrument("DEMO", "Demo Beispiel AG", "", "EUR");
    private static final Listing XETRA = venue("ETR", "Demo Xetra", "EUR"), LOCAL = venue("STU", "Demo Stuttgart", "EUR"),
            ABROAD = venue("NYS", "Demo New York", "USD");

    private final Map<String, Consumer<MarketDataSnapshot>> feeds = new ConcurrentHashMap<>();
    private final AtomicBoolean online = new AtomicBoolean();
    private ConnectionController connection;
    private DesktopContext context;
    private Stage stage;
    private WorkspacePanel panel;

    private static Listing venue(String exchange, String name, String currency) {
        return new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, name, currency, null);
    }

    @BeforeAll static void start() {
        Platform.startup(() -> Platform.setImplicitExit(false));
    }

    @BeforeEach void open() throws Exception {
        MarketDataPort prices = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                feeds.put(listing.exchangeId(), onSnapshot);
                return () -> feeds.remove(listing.exchangeId(), onSnapshot);
            }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(DEMO), value -> List.of(XETRA, LOCAL, ABROAD), null, prices, List::of);
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { online.set(true); }
            @Override public boolean isConnected() { return online.get(); }
            @Override public void close() { online.set(false); }
        };
        onFx(() -> {
            connection = new ConnectionController(broker);
            context = new DesktopContext(overview, null, null, null, null, connection, null, Runnable::run);
            stage = new Stage();
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            if (panel != null) panel.close();
            connection.close();
            stage.close();
            return null;
        });
    }

    @Test void theQuoteWindowSaysWhatIsMissingAndKeepsTheLastPrice() throws Exception {
        show(() -> new QuotePanel(state(PanelKind.QUOTE), context, null), 360, 220);
        assertEquals("Noch kein Wert gewählt.", onFx(() -> empty().text()));
        onFx(() -> { panel.selectionChanged(new Selection(DEMO, XETRA)); return null; });
        assertTrue(onFx(() -> empty().text()).startsWith("Kurse gibt es, sobald du mit dem Broker verbunden bist"));

        // The way out stands right there.
        onFx(() -> { ((Button) panel.node().lookup(".empty-action")).fire(); return null; });
        await(() -> feeds.containsKey("ETR"));
        feeds.get("ETR").accept(quote(XETRA, "102", "100", "99", "103"));
        await(() -> text(".value-large").equals("102,00"));
        assertEquals("+2,00 (+2,00 %)", text(".heading"));
        assertTrue(onFx(() -> panel.node().lookup(".heading").getStyleClass().contains("price-up")));
        assertEquals(0.75, onFx(() -> ((RangeBar) panel.node().lookup(".range-bar")).share()), 0.001);
        assertTrue(text(".panel-status").startsWith("Echtzeit · "), "no provider code such as realtime");
        assertEquals("101,90 × 1.500", onFx(() -> facts().get("Geld")));
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), "quote-window.png");
            return null;
        });

        // Loading again keeps the price, greyed, instead of an empty window.
        onFx(() -> { panel.refresh(); return null; });
        assertEquals("102,00", text(".value-large"));
        assertTrue(onFx(this::greyed));
        feeds.get("ETR").accept(quote(XETRA, "101", "100", "99", "103"));
        await(() -> text(".value-large").equals("101,00") && !greyed());

        // Another exchange is chosen in the title bar; its price is not the former one.
        ComboBox<?> venues = onFx(() -> (ComboBox<?>) panel.headerControls().get(0));
        assertEquals(3, onFx(() -> venues.getItems().size()));
        assertFalse(onFx(venues::isDisabled));
        onFx(() -> { panel.selectionChanged(new Selection(DEMO, ABROAD)); return null; });
        assertEquals("Kurse werden geladen …", onFx(() -> empty().text()));
        assertEquals("Demo New York · USD", onFx(() -> labelOf(venues)));
    }

    @Test void theExchangesStayReadableAndSurviveAReload() throws Exception {
        show(() -> new ExchangesPanel(state(PanelKind.EXCHANGES), context, null), 760, 260);
        onFx(() -> { connection.connect(); return null; });
        await(() -> connection.state() == ConnectionController.State.CONNECTED);
        onFx(() -> { panel.selectionChanged(new Selection(DEMO, XETRA)); return null; });
        await(() -> feeds.size() == 3);
        TableView<?> table = onFx(() -> (TableView<?>) panel.node().lookup("#exchange-comparison"));
        feeds.get("ETR").accept(quote(XETRA, "102", "100", "99", "103"));
        feeds.get("STU").accept(quote(LOCAL, "101.8", "100", "99", "103"));
        feeds.get("NYS").accept(quote(ABROAD, "119", "118", "117", "120"));
        await(() -> table.getItems().size() == 3 && text(".panel-status").equals("3 Handelsplätze · 3 mit aktuellen Kursen"));
        assertEquals(List.of("Börse", "Währung", "Geld", "Stück", "Brief", "Stück", "Spread", "Spread %", "Letzter", "Zeit", "Aktualität"),
                onFx(() -> titles(table)));
        Thread.sleep(120);
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), "exchanges-760.png");
            stage.setWidth(400);
            return null;
        });
        // In a narrow window the names and prices stay, and what has left is still known.
        await(() -> titles(table).size() < 8);
        assertTrue(onFx(() -> titles(table)).containsAll(List.of("Börse", "Geld", "Brief", "Letzter")), () -> titles(table).toString());
        assertEquals(11, onFx(() -> TableColumns.on(table).wanted().size()));
        assertTrue(onFx(() -> table.getVisibleLeafColumns().stream().mapToDouble(column -> column.getWidth()).sum() <= table.getWidth()));
        Thread.sleep(150);
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), "exchanges-400.png");
            return null;
        });

        // Loading again keeps the last prices, said to be outdated, until an exchange has sent a new one.
        onFx(() -> { panel.refresh(); return null; });
        await(() -> !greyed());
        assertEquals(List.of("101,90", "101,70", "118,90"), onFx(() -> cells(table, "Geld")));
        assertEquals(List.of("veraltet", "veraltet", "veraltet"), onFx(() -> cells(table, "Aktualität")));
        feeds.get("STU").accept(quote(LOCAL, "101.5", "100", "99", "103"));
        await(() -> cells(table, "Geld").equals(List.of("101,90", "101,40", "118,90")));
        assertEquals(List.of("veraltet", "Echtzeit", "veraltet"), onFx(() -> cells(table, "Aktualität")));

        // A filter without a hit says so and offers the way back.
        onFx(() -> { ((SearchField) panel.node().lookup(".search-field")).setText("gibt es nicht"); return null; });
        assertEquals("Kein Handelsplatz passt zum Filter.", onFx(() -> empty().text()));
        onFx(() -> { ((Button) panel.node().lookup(".empty-action")).fire(); return null; });
        assertEquals(3, onFx(() -> table.getItems().size()));
    }

    // ---- the window under test ----

    private static PanelState state(PanelKind kind) {
        return new PanelState("demo-1", kind, null, null, 0, 0, false);
    }

    private void show(Callable<WorkspacePanel> made, double width, double height) throws Exception {
        onFx(() -> {
            panel = made.call();
            stage.setScene(new Scene(new StackPane(panel.node()), width, height));
            Theme.METAL.apply(stage.getScene());
            stage.show();
            return null;
        });
    }

    private static MarketDataSnapshot quote(Listing listing, String last, String previous, String low, String high) {
        Instant now = Instant.now();
        BigDecimal price = new BigDecimal(last), tenth = new BigDecimal("0.1");
        return new MarketDataSnapshot(listing, "realtime", Optional.of(new Quote(price, BigDecimal.TEN, now)),
                Optional.of(new Quote(price.subtract(tenth), new BigDecimal(1500), now)), Optional.of(new Quote(price.add(tenth), new BigDecimal(800), now)),
                Optional.of(new BigDecimal(previous)), Optional.of(new BigDecimal(previous)), Optional.of(new BigDecimal(high)),
                Optional.of(new BigDecimal(low)), Optional.of(new BigDecimal(123456)), now);
    }

    private EmptyState empty() {
        panel.node().applyCss();
        ((Parent) panel.node()).layout();
        return (EmptyState) panel.node().lookup(".empty-state");
    }

    private boolean greyed() {
        return panel.node().lookup("." + StaleData.STYLE_CLASS) != null;
    }

    private Map<String, String> facts() {
        Map<String, String> facts = new java.util.LinkedHashMap<>();
        List<Label> labels = new ArrayList<>();
        for (Node node : ((Parent) panel.node().lookup(".facts")).getChildrenUnmodifiable()) labels.add((Label) node);
        for (int k = 0; k + 1 < labels.size(); k += 2) facts.put(labels.get(k).getText(), labels.get(k + 1).getText());
        return facts;
    }

    /** The entries of a column by exchange: Xetra, Stuttgart, New York. */
    private static <T> List<String> cells(TableView<T> table, String title) {
        List<String> found = new ArrayList<>();
        for (String exchange : List.of("Demo Xetra", "Demo Stuttgart", "Demo New York")) {
            for (int k = 0; k < table.getItems().size(); k++) {
                int row = k;
                if (!exchange.equals(table.getColumns().get(0).getCellData(row))) continue;
                table.getColumns().stream().filter(column -> title.equals(column.getText())).findFirst()
                        .ifPresent(column -> found.add(String.valueOf(column.getCellData(row))));
            }
        }
        return found;
    }

    private static List<String> titles(TableView<?> table) {
        return table.getVisibleLeafColumns().stream().map(column -> column.getText()).toList();
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static String labelOf(ComboBox<?> box) {
        return ((ComboBox) box).getConverter().toString(box.getValue());
    }

    private String text(String selector) throws Exception {
        return onFx(() -> panel.node().lookup(selector) instanceof Label label ? label.getText() : "");
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(25);
        }
        fail("Not reached in time.");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
