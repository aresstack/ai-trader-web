package demo.ui.fx.panel;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.port.HistoricalDataPort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.MarketDataPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.ColourGroup;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.application.workspace.WorkspaceConfiguration;
import com.aresstack.aitrader.application.workspace.WorkspaceState;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.dnd.InstrumentDrag;
import demo.ui.fx.dnd.InstrumentTransfer;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.shell.PanelRegistry;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TableView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Instrument-bound windows in the real central area: fresh windows follow the window worked in and
 * have an empty search in the title only while there is none,
 * drops change the target window only, several venue windows show different instruments, a
 * double-click on a venue opens a new chart on that listing with every listing choosable, windows of
 * one colour change together, and links and instruments are stored with the perspective.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InstrumentPanelInteractionTest {
    @TempDir Path home;

    private final Instrument sap = new Instrument("SAP", "SAP SE", "", "EUR", "", "716460", null, List.of("ETR", "FRA", "TGT"));
    private final Instrument eon = new Instrument("EOAN", "E.ON SE", "", "EUR", "", "ENAG99", null, List.of("ETR", "FRA"));
    private final Listing sapEtr = new Listing(new ListingId("SAP.ETR"), "SAP", "ETR", "Xetra", "EUR", null);
    private final Listing sapFra = new Listing(new ListingId("SAP.FRA"), "SAP", "FRA", "Frankfurt", "EUR", null);
    private final Listing sapTgt = new Listing(new ListingId("SAP.TGT"), "SAP", "TGT", "Tradegate", "EUR", null);
    private final Listing eonEtr = new Listing(new ListingId("EOAN.ETR"), "EOAN", "ETR", "Xetra", "EUR", null);
    private final Listing eonFra = new Listing(new ListingId("EOAN.FRA"), "EOAN", "FRA", "Frankfurt", "EUR", null);

    @Test void dropsAssignInstrumentsPerWindowAndVenueDoubleClickOpensANewChart() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        MarketDataPort marketData = new MarketDataPort() {
            @Override public MarketDataSnapshot load(Listing value) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing value, Consumer<MarketDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                onSnapshot.accept(new MarketDataSnapshot(value, "realtime", quote("100.10"), quote("100.00"), quote("100.20"),
                        Optional.of(new BigDecimal("99")), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        Instant.now()));
                return () -> { };
            }
        };
        HistoricalDataPort history = new HistoricalDataPort() {
            @Override public HistoricalDataSnapshot load(Listing value, HistoryRequest request) { throw new UnsupportedOperationException(); }
            @Override public Subscription subscribe(Listing value, HistoryRequest request,
                                                    Consumer<HistoricalDataSnapshot> onSnapshot, Consumer<Throwable> onError) {
                onSnapshot.accept(new HistoricalDataSnapshot(value, request.period(), List.of(), null, null));
                return () -> { };
            }
        };
        InstrumentSearchPort search = query -> List.of(sap, eon).stream()
                .filter(instrument -> instrument.name().toLowerCase().contains(query.toLowerCase())
                        || instrument.id().equalsIgnoreCase(query)).toList();
        MarketOverview overview = new MarketOverview(search,
                instrument -> instrument.id().equals("SAP") ? List.of(sapEtr, sapFra, sapTgt) : List.of(eonEtr, eonFra),
                history, marketData, List::of);
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        ExecutorService worker = Executors.newCachedThreadPool();
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        ListingPreference xetra = (instrument, listings) -> listings.stream().filter(l -> l.exchangeId().equals("ETR")).findFirst();
        WorkspaceCommandBus bus = new WorkspaceCommandBus(perspectives, overview, xetra, null, null, worker);
        ConnectionController[] connection = new ConnectionController[1];
        FxWorkspace[] workspace = new FxWorkspace[1];
        PanelRegistry[] registry = new PanelRegistry[1];
        PanelHost[] host = new PanelHost[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                connection[0].connect();
                return null;
            });
            awaitTrue(() -> connection[0].state() == ConnectionController.State.CONNECTED);
            onFx(() -> {
                DesktopContext context = new DesktopContext(overview, null, null, null, null, connection[0], xetra, worker);
                workspace[0] = new FxWorkspace(perspectives.active(), bus);
                registry[0] = new PanelRegistry(workspace[0], new PanelFactory(context));
                host[0] = new PanelHost(workspace[0], registry[0]);
                stage[0] = new Stage();
                Scene scene = new Scene(host[0], 1280, 820);
                Theme.METAL.apply(scene);
                stage[0].setScene(scene);
                stage[0].show();
                return null;
            });
            // Hamburger menu "Börsenplätze" twice with nothing in focus yet: two new windows, each with a search in its title.
            String first = bus.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.EXCHANGES)).get(60, TimeUnit.SECONDS).reference();
            String second = bus.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.EXCHANGES)).get(60, TimeUnit.SECONDS).reference();
            awaitTrue(() -> host[0].panelNode(first) != null && host[0].panelNode(second) != null);
            InstrumentPanelFrame firstFrame = frame(registry[0], first);
            InstrumentPanelFrame secondFrame = frame(registry[0], second);
            for (String id : List.of(first, second)) {
                assertTrue(workspace[0].state().panel(id).orElseThrow().followsFocus(), "a fresh window starts linked");
                assertTrue(onFx(frame(registry[0], id)::emptyStateShown), "and is empty while there is nothing to follow");
                assertEquals("", onFx(frame(registry[0], id)::emptyHeading));
                assertNotNull(onFx(() -> host[0].widget(id).lookup("#instrument-search-" + id)), "the search stands where the code will be");
                assertNull(onFx(() -> host[0].widget(id).lookup("#instrument-code-" + id)));
            }
            onFx(() -> {
                for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                    theme.apply(stage[0].getScene());
                    stage[0].getScene().getRoot().applyCss();
                    stage[0].getScene().getRoot().layout();
                    UiPreview.write(stage[0].getScene().getRoot(), "instrument-empty-" + theme.name().toLowerCase() + ".png");
                }
                Theme.METAL.apply(stage[0].getScene());
                return null;
            });

            // A drag from the watchlist carries the instrument through the dragboard token.
            String token = (String) InstrumentDrag.content(InstrumentTransfer.of("SAP SE", sapFra, "", "716460")).get(InstrumentDrag.FORMAT);
            InstrumentTransfer dragged = InstrumentDrag.resolve(token).orElseThrow();
            assertEquals(sapFra, dragged.listing());
            assertTrue(InstrumentDrag.resolve("foreign").isEmpty(), "foreign drags are ignored");
            // A pick in a list reaches both, as no window leads yet.
            bus.execute(WorkspaceCommand.SelectInstrument.of(WorkspaceState.DEFAULT_GROUP, eon, eonEtr)).get(60, TimeUnit.SECONDS);
            awaitTrue(() -> !firstFrame.emptyStateShown() && !secondFrame.emptyStateShown());
            assertEquals("ENAG99", onFx(() -> firstFrame.lead().code().getText()));
            // Whatever is dropped on a window becomes its own instrument, and the linked one follows it.
            onFx(() -> { firstFrame.assign(dragged); return null; });
            awaitTrue(() -> workspace[0].state().selectionOf(second).map(shown -> sapFra.equals(shown.listing())).orElse(false));
            assertFalse(workspace[0].state().panel(first).orElseThrow().linked());
            assertTrue(workspace[0].state().panel(second).orElseThrow().followsFocus());
            awaitTrue(() -> secondFrame.lead().code().getText().equals("716460"));
            // A click on the code of the second window makes it a search, which finds and takes E.ON.
            onFx(() -> {
                secondFrame.lead().choose();
                CompactInstrumentSearch box = secondFrame.lead().search();
                assertSame(box.field(), host[0].widget(second).lookup("#instrument-search-" + second));
                box.field().setText("E.ON");
                box.finder().search();
                return null;
            });
            awaitTrue(() -> workspace[0].state().selectionOf(second).map(shown -> shown.instrument().id().equals("EOAN")).orElse(false));
            assertFalse(workspace[0].state().panel(second).orElseThrow().linked(), "naming an instrument unlinks the window");
            assertNotNull(onFx(() -> host[0].widget(second).lookup("#instrument-code-" + second)), "and the code is back");
            WorkspaceState state = workspace[0].state();
            assertEquals(sapFra, state.selectionOf(first).orElseThrow().listing(), "the dropped venue is kept");
            assertEquals("EOAN", state.selectionOf(second).orElseThrow().instrument().id());
            assertEquals(eonEtr, state.selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().listing(), "group A untouched");
            awaitTrue(() -> !firstFrame.emptyStateShown() && !secondFrame.emptyStateShown());
            TableView<?> firstTable = onFx(() -> (TableView<?>) host[0].panelNode(first).lookup(".table-view"));
            TableView<?> secondTable = onFx(() -> (TableView<?>) host[0].panelNode(second).lookup(".table-view"));
            awaitTrue(() -> firstTable.getItems().size() == 3 && secondTable.getItems().size() == 2);
            assertTrue(onFx(() -> host[0].widget(first).getTitle()).contains("SAP"));
            assertTrue(onFx(() -> host[0].widget(second).getTitle()).contains("E.ON"));
            onFx(() -> {
                stage[0].getScene().getRoot().applyCss();
                stage[0].getScene().getRoot().layout();
                UiPreview.write(stage[0].getScene().getRoot(), "instrument-two-venue-windows.png");
                return null;
            });

            // Double-click (or Enter) on Tradegate: a new chart window on exactly that listing.
            int panelsBefore = workspace[0].state().panels().size();
            onFx(() -> {
                @SuppressWarnings("unchecked")
                TableView<Object> table = (TableView<Object>) firstTable;
                Object tradegate = table.getItems().stream()
                        .filter(row -> ((com.aresstack.aitrader.application.exchanges.VenueOffer) row).listing().equals(sapTgt))
                        .findFirst().orElseThrow();
                table.getSelectionModel().select(tradegate);
                table.fireEvent(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.ENTER, false, false, false, false));
                return null;
            });
            awaitTrue(() -> workspace[0].state().panels().size() == panelsBefore + 1);
            PanelState chart = workspace[0].state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                    .reduce((a, b) -> b).orElseThrow();
            assertFalse(chart.linked(), "the new chart is independent");
            awaitTrue(() -> workspace[0].state().selectionOf(chart.panelId()).map(s -> sapTgt.equals(s.listing())).orElse(false));
            assertEquals("SAP", workspace[0].state().selectionOf(first).orElseThrow().instrument().id(), "the venue window stays");
            // The chart's venue choice offers every listing, not just the preselected one.
            awaitTrue(() -> host[0].panelNode(chart.panelId()) != null);
            awaitTrue(() -> {
                ComboBox<?> listings = (ComboBox<?>) host[0].panelNode(chart.panelId()).lookup("#chart-listings");
                return listings != null && listings.getItems().size() == 3 && sapTgt.equals(listings.getValue());
            });
            // Choosing another venue in the chart changes this chart only.
            onFx(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<Listing> listings = (ComboBox<Listing>) host[0].panelNode(chart.panelId()).lookup("#chart-listings");
                listings.setValue(sapFra);
                return null;
            });
            awaitTrue(() -> workspace[0].state().selectionOf(chart.panelId()).map(s -> sapFra.equals(s.listing())).orElse(false));
            assertEquals(eonEtr, workspace[0].state().selection(WorkspaceState.DEFAULT_GROUP).orElseThrow().listing());

            // Menu "Unternehmen" while working in that chart: the new window follows the chart.
            bus.execute(new WorkspaceCommand.FocusPanel(chart.panelId())).get(60, TimeUnit.SECONDS);
            String company = bus.execute(WorkspaceCommand.OpenPanel.fresh(PanelKind.COMPANY)).get(60, TimeUnit.SECONDS).reference();
            awaitTrue(() -> host[0].panelNode(company) != null);
            InstrumentPanelFrame companyFrame = frame(registry[0], company);
            assertTrue(workspace[0].state().panel(company).orElseThrow().followsFocus());
            assertEquals(sapFra, workspace[0].state().selectionOf(company).orElseThrow().listing());
            awaitTrue(() -> !companyFrame.emptyStateShown());
            awaitTrue(() -> onFx(() -> host[0].widget(company).getTitle()).contains("SAP"));
            onFx(() -> { companyFrame.assign(InstrumentTransfer.of(eon, eonFra)); return null; });
            awaitTrue(() -> workspace[0].state().selectionOf(company).map(s -> eonFra.equals(s.listing())).orElse(false));
            assertEquals(sapFra, workspace[0].state().selectionOf(chart.panelId()).orElseThrow().listing(), "the chart stays on SAP");

            // Two windows of one colour: the second one takes what the first one shows, and either changes both.
            bus.execute(new WorkspaceCommand.LinkPanel(second, ColourGroup.YELLOW.id())).get(60, TimeUnit.SECONDS);
            bus.execute(new WorkspaceCommand.LinkPanel(first, ColourGroup.YELLOW.id())).get(60, TimeUnit.SECONDS);
            awaitTrue(() -> host[0].widget(first).getTitle().contains("E.ON"));
            onFx(() -> { firstFrame.assign(InstrumentTransfer.of(sap, sapEtr)); return null; });
            awaitTrue(() -> host[0].widget(second).getTitle().contains("SAP") && host[0].widget(first).getTitle().contains("SAP"));
            assertEquals(eonFra, workspace[0].state().selectionOf(company).orElseThrow().listing(), "a window without the colour stays");

            // Instruments, venues and links are stored with the perspective.
            perspectives.saveNow();
            String json = Files.readString(home.resolve("perspectives.json"));
            assertTrue(json.contains("\"listingId\" : \"SAP.FRA\""), json);
            WorkspaceConfiguration stored = new JsonWorkspaceStore(home.resolve("perspectives.json")).load().perspectives().stream()
                    .filter(configuration -> configuration.id().equals(perspectives.activeId())).findFirst().orElseThrow();
            assertTrue(stored.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.CHART && panel.selection() != null
                    && "SAP.FRA".equals(panel.selection().listingId())), "the chart's own venue is stored");
            assertTrue(stored.panels().stream().anyMatch(panel -> panel.kind() == PanelKind.EXCHANGES
                    && ColourGroup.YELLOW.id().equals(panel.group())), "the colour is stored");
            assertTrue(stored.selections().keySet().stream().noneMatch(PanelState::isOwnGroup));

            // The next start, before the login: the chart is open again and says what it waits for.
            Perspectives next = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
            next.load();
            WorkspaceCommandBus nextBus = new WorkspaceCommandBus(next, overview, xetra, null, null, worker);
            PanelRegistry[] nextRegistry = new PanelRegistry[1];
            PanelHost[] nextHost = new PanelHost[1];
            Stage[] nextStage = new Stage[1];
            try {
                onFx(() -> {
                    DesktopContext context = new DesktopContext(overview, null, null, null, null, connection[0], xetra, worker);
                    FxWorkspace restored = new FxWorkspace(next.active(), nextBus);
                    nextRegistry[0] = new PanelRegistry(restored, new PanelFactory(context));
                    nextHost[0] = new PanelHost(restored, nextRegistry[0]);
                    nextStage[0] = new Stage();
                    nextStage[0].setScene(new Scene(nextHost[0], 1280, 820));
                    nextStage[0].show();
                    return null;
                });
                nextBus.restoreAllSelections();
                String waiting = next.active().state().panels().stream().filter(panel -> panel.kind() == PanelKind.CHART)
                        .map(PanelState::panelId).findFirst().orElseThrow();
                awaitTrue(() -> nextHost[0].panelNode(waiting) != null);
                InstrumentPanelFrame waitingFrame = frame(nextRegistry[0], waiting);
                assertTrue(onFx(waitingFrame::emptyStateShown));
                assertEquals("SAP SE", onFx(waitingFrame::emptyHeading), "the window names what it waits for");
                assertEquals("716460", onFx(() -> waitingFrame.lead().code().getText()), "in its title as well");
                next.saveNow();
                assertTrue(Files.readString(home.resolve("perspectives.json")).contains("\"listingId\" : \"SAP.FRA\""),
                        "a save before the login keeps the instrument");
                nextBus.connectionChanged(com.aresstack.aitrader.application.workspace.ConnectionState.CONNECTED);
                awaitTrue(() -> !onFx(waitingFrame::emptyStateShown));
                assertEquals(sapFra, next.active().state().selectionOf(waiting).orElseThrow().listing(), "after the login it is SAP again");
            } finally {
                onFx(() -> {
                    if (nextHost[0] != null) nextHost[0].closeAll();
                    if (nextRegistry[0] != null) nextRegistry[0].close();
                    if (nextStage[0] != null) nextStage[0].close();
                    return null;
                });
                next.close();
            }
        } finally {
            onFx(() -> {
                if (host[0] != null) host[0].closeAll();
                if (registry[0] != null) registry[0].close();
                if (stage[0] != null) stage[0].close();
                if (connection[0] != null) connection[0].close();
                return null;
            });
            perspectives.close();
            worker.shutdownNow();
            Platform.exit();
        }
    }

    private static InstrumentPanelFrame frame(PanelRegistry registry, String panelId) {
        return (InstrumentPanelFrame) registry.existing(panelId).orElseThrow();
    }

    private static Optional<MarketDataSnapshot.Quote> quote(String price) {
        return Optional.of(new MarketDataSnapshot.Quote(new BigDecimal(price), BigDecimal.TEN, Instant.now()));
    }

    private static void awaitTrue(java.util.concurrent.Callable<Boolean> condition) throws Exception {
        for (int i = 0; i < 150; i++) {
            if (onFx(condition)) return;
            Thread.sleep(40);
        }
        fail("Condition not met within timeout.");
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> operation) throws Exception {
        if (Platform.isFxApplicationThread()) return operation.call();
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
