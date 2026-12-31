package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.port.TickHistoryPort;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.timesales.TimeAndSales;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.CommandResult;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelSettings;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Workspace;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.MarketDataSnapshot.Quote;
import com.aresstack.aitrader.domain.TickHistoryRequest;
import com.aresstack.aitrader.domain.TickHistorySnapshot;
import com.aresstack.aitrader.domain.TradeTick;
import com.aresstack.aitrader.domain.depth.BookEntry;
import com.aresstack.aitrader.domain.depth.BookSide;
import com.aresstack.aitrader.domain.depth.MarketDepthUpdate;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.connection.StaleData;
import demo.ui.fx.ui.EmptyState;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.fail;

/** One window of the quotes on an invented market, for tests: the test says who is connected, what time it is and which price comes. */
final class QuoteBench implements AutoCloseable {
    /** A Wednesday before noon: the German venues trade, New York has not opened yet. */
    static final Instant MORNING = Instant.parse("2026-01-14T10:00:00Z");
    static final Instrument SHARE = new Instrument("DEMO", "Demo Beispiel AG", "", "EUR", "DE000DEMO000", "DEMO00", BigDecimal.ONE, List.of(), "DBA", "Aktie");
    static final Instrument INDEX = new Instrument("DEMO-X", "Demo Index", "", "EUR", "", "", BigDecimal.ONE, List.of(), "IND", "Index");
    static final Listing XETRA = venue("ETR", "Demo Xetra", "EUR"), LOCAL = venue("STU", "Demo Stuttgart", "EUR"), ABROAD = venue("NYSE", "Demo New York", "USD");

    final Map<String, Consumer<MarketDataSnapshot>> feeds = new ConcurrentHashMap<>();
    /** Where a security is traded, by its id; whatever is not named here is traded at all three. */
    final Map<String, List<Listing>> venues = new ConcurrentHashMap<>();
    /** Who follows the order book of a venue, and whom to tell that it broke off. */
    final Map<String, Consumer<MarketDepthUpdate>> books = new ConcurrentHashMap<>();
    final Map<String, Consumer<Throwable>> breaks = new ConcurrentHashMap<>();
    /** Who follows the single trades of a venue: what was asked for, whom to answer, and whom to tell that it broke off. */
    record Asked(TickHistoryRequest request, Consumer<TickHistorySnapshot> answer, Consumer<Throwable> broke) {
    }
    final Map<String, Asked> trades = new ConcurrentHashMap<>();
    /** What the window has asked the program to do. Only its own settings take effect. */
    final List<WorkspaceCommand> commands = new CopyOnWriteArrayList<>();
    final FxWorkspace workspace = new FxWorkspace(new Workspace(WorkspaceState.empty("demo", "Demo")), this::done);
    final ResearchServices services = new ResearchServices();
    final ConnectionController connection;
    final DesktopContext context;
    WorkspacePanel panel;
    private final Stage stage;
    private volatile Instant now = MORNING;
    private PanelState state;

    private QuoteBench(CostPlanning costs) {
        AtomicBoolean online = new AtomicBoolean();
        connection = new ConnectionController(new BrokerSessionPort() {
            @Override public void connect() { online.set(true); }
            @Override public boolean isConnected() { return online.get(); }
            @Override public void close() { online.set(false); }
        });
        MarketDataPort prices = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing listing) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing listing, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                feeds.put(listing.exchangeId(), onSnapshot);
                return () -> feeds.remove(listing.exchangeId(), onSnapshot);
            }
            @Override public Subscription subscribeDepth(Listing listing, int levels, Consumer<MarketDepthUpdate> onUpdate, Consumer<Throwable> onError) {
                breaks.put(listing.exchangeId(), onError);
                books.put(listing.exchangeId(), onUpdate);
                return () -> books.remove(listing.exchangeId(), onUpdate);
            }
        };
        Clock clock = new Clock() {
            @Override public ZoneId getZone() { return ZoneOffset.UTC; }
            @Override public Clock withZone(ZoneId zone) { return this; }
            @Override public Instant instant() { return now; }
        };
        TickHistoryPort ticks = (listing, request, onSnapshot, onError) -> {
            Asked asked = new Asked(request, onSnapshot, onError);
            trades.put(listing.exchangeId(), asked);
            return () -> trades.remove(listing.exchangeId(), asked);
        };
        MarketOverview overview = new MarketOverview(query -> List.of(SHARE), value -> venues.getOrDefault(value.id(), List.of(XETRA, LOCAL, ABROAD)), null, prices, List::of);
        TradingDesk none = TradingDesk.unavailable();
        TradingDesk desk = new TradingDesk(new TradingEnvironment(TradingMode.DEMO, clock, Runnable::run), none.data(), costs, none.derivatives(), none.strategies(),
                none.plans(), none.monitor(), none.history(), none.evaluation());
        context = new DesktopContext(overview, null, null, null, null, connection, null, Runnable::run, null, null, null, null, null, null,
                new TimeAndSales(ticks, clock), null, null, desk, services);
        stage = new Stage();
    }

    static QuoteBench open(CostPlanning costs) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another test of this JVM started the toolkit.
        }
        return onFx(() -> new QuoteBench(costs));
    }

    /** Fees that are the same for every order, by the id of the exchange. */
    static CostPlanning fees(Map<String, String> byExchange) {
        List<FeeRule> rules = byExchange.entrySet().stream().map(fee -> new FeeRule(fee.getKey(), "", "", fee.getKey(), "", "", null, null, LocalDate.of(2026, 1, 1), null,
                "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, new FeeSchedule(new BigDecimal(fee.getValue()), null, null, null), BigDecimal.ZERO,
                FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Beispiel", MORNING)).toList();
        return TariffCostPlanning.on(new FeeTariff("beispiel", ZoneId.of("Europe/Berlin"), rules, "Beispiel", true));
    }

    static Listing venue(String exchange, String name, String currency) {
        return new Listing(new ListingId("DEMO." + exchange), "DEMO", exchange, name, currency, BigDecimal.ONE);
    }

    private CompletableFuture<CommandResult> done(WorkspaceCommand command) {
        commands.add(command);
        if (command instanceof WorkspaceCommand.ConfigureTimeAndSales change && state.settings() instanceof PanelSettings.TimeAndSalesSettings before) {
            state = state.withSettings(new PanelSettings.TimeAndSalesSettings(change.window() == null ? before.window() : change.window(),
                    change.filter() == null ? before.filter() : change.filter()));
            panel.apply(state);
        }
        return CompletableFuture.completedFuture(CommandResult.ok(workspace.state()));
    }

    void time(Instant instant) {
        now = instant;
    }

    /** Puts the window on screen. */
    void show(PanelKind kind, Function<PanelState, WorkspacePanel> made, double width, double height) throws Exception {
        onFx(() -> {
            state = new PanelState("demo-1", kind, null, null, 0, 0, false);
            panel = made.apply(state);
            stage.setScene(new Scene(new StackPane(panel.node()), width, height));
            Theme.METAL.apply(stage.getScene());
            stage.show();
            return null;
        });
    }

    void width(double width) throws Exception {
        onFx(() -> {
            stage.setWidth(width);
            return null;
        });
    }

    void connect() throws Exception {
        onFx(() -> {
            connection.connect();
            return null;
        });
        await("connected", () -> connection.state() == ConnectionController.State.CONNECTED);
    }

    /** A price of now, with 1,500 pieces wanted and 800 offered. */
    void quote(Listing listing, String bid, String ask) throws Exception {
        await("somebody follows " + listing.venue(), () -> feeds.containsKey(listing.exchangeId()));
        feeds.get(listing.exchangeId()).accept(snapshot(listing, bid, ask));
    }

    /** An order book of now; every line is a price, a space and the pieces that wait there. */
    void book(Listing listing, List<String> bids, List<String> asks) throws Exception {
        await("somebody follows the book of " + listing.venue(), () -> books.containsKey(listing.exchangeId()));
        books.get(listing.exchangeId()).accept(new MarketDepthUpdate.Snapshot(entries(BookSide.BID, bids), entries(BookSide.ASK, asks), "realtime", now));
    }

    /** All trades of a venue so far, the oldest first; every line is a time of this day in London, a price and the pieces. */
    void trades(Listing listing, List<String> lines) throws Exception {
        await("somebody follows the trades of " + listing.venue(), () -> trades.containsKey(listing.exchangeId()));
        Asked asked = trades.get(listing.exchangeId());
        asked.answer().accept(new TickHistorySnapshot(listing, asked.request(), lines.stream().map(line -> line.split(" ")).map(line -> new TradeTick(
                LocalDate.ofInstant(now, ZoneOffset.UTC).atTime(LocalTime.parse(line[0])).toInstant(ZoneOffset.UTC), new BigDecimal(line[1]), new BigDecimal(line[2]))).toList(), 0, now));
    }

    private List<BookEntry> entries(BookSide side, List<String> lines) {
        return lines.stream().map(line -> line.split(" ")).map(line -> new BookEntry(side, Optional.of(new BigDecimal(line[0])), new BigDecimal(line[1]),
                Optional.of(now), Optional.empty(), OptionalInt.of(3))).toList();
    }

    MarketDataSnapshot snapshot(Listing listing, String bid, String ask) {
        BigDecimal offered = new BigDecimal(ask);
        return new MarketDataSnapshot(listing, "realtime", Optional.of(new Quote(offered, BigDecimal.TEN, now)),
                Optional.of(new Quote(new BigDecimal(bid), new BigDecimal(1500), now)), Optional.of(new Quote(offered, new BigDecimal(800), now)),
                Optional.of(new BigDecimal(100)), Optional.of(new BigDecimal(100)), Optional.of(new BigDecimal(103)), Optional.of(new BigDecimal(99)),
                Optional.of(new BigDecimal(123456)), now);
    }

    void shot(String name) throws Exception {
        onFx(() -> {
            UiPreview.write(stage.getScene().getRoot(), name);
            return null;
        });
    }

    /** Picks the entry with this label from a drop-down, as a click does. */
    void choose(String selector, String label) throws Exception {
        onFx(() -> {
            find(selector, MenuButton.class).getItems().stream().filter(item -> label.equals(item.getText())).findFirst().orElseThrow().fire();
            return null;
        });
    }

    /** Types into a field and presses Enter. */
    void type(String selector, String text) throws Exception {
        onFx(() -> {
            TextField field = find(selector, TextField.class);
            field.setText(text);
            field.fireEvent(new ActionEvent());
            return null;
        });
    }

    // ---- to be asked on the FX thread ----

    <T extends Node> T find(String selector, Class<T> kind) {
        return kind.cast(panel.node().lookup(selector));
    }

    String text(String selector) {
        Node found = panel.node().lookup(selector);
        return found == null || !shown(found) ? "" : found instanceof Labeled label ? label.getText() : found instanceof Text words ? words.getText() : "";
    }

    /** What stands there instead of the content. */
    EmptyState empty() {
        panel.node().applyCss();
        ((Parent) panel.node()).layout();
        List<Node> all = List.copyOf(panel.node().lookupAll(".empty-state"));
        return (EmptyState) all.stream().filter(QuoteBench::shown).findFirst().orElse(all.isEmpty() ? null : all.getFirst());
    }

    boolean greyed() {
        return panel.node().lookup("." + StaleData.STYLE_CLASS) != null;
    }

    /** The texts of all labels with this style, in the order they stand on screen. */
    List<String> texts(String selector) {
        List<String> found = new ArrayList<>();
        panel.node().lookupAll(selector).forEach(node -> {
            if (node instanceof Labeled label && shown(label)) found.add(label.getText());
        });
        return found;
    }

    static boolean shown(Node node) {
        for (Node step = node; step != null; step = step.getParent()) if (!step.isVisible()) return false;
        return true;
    }

    static void await(String what, Callable<Boolean> condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(60);
        while (System.nanoTime() < deadline) {
            if (Boolean.TRUE.equals(onFx(condition))) return;
            Thread.sleep(25);
        }
        fail("Not in time: " + what);
    }

    static <T> T onFx(Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        try {
            return task.get(60, TimeUnit.SECONDS);
        } catch (ExecutionException failure) {
            if (failure.getCause() instanceof Error error) throw error;
            throw failure.getCause() instanceof Exception cause ? cause : failure;
        }
    }

    @Override public void close() throws Exception {
        onFx(() -> {
            if (panel != null) panel.close();
            connection.close();
            stage.close();
            return null;
        });
    }
}
