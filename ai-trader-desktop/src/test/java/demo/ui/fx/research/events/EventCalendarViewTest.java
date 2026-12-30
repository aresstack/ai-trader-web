package demo.ui.fx.research.events;

import com.aresstack.aitrader.adapter.demo.app.DemoEventCalendar;
import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.EventTableImport;
import com.aresstack.aitrader.application.events.EventWatch;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.Pane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The calendar view with synthetic tables: import, filters, peers, the holding period check (T03),
 * one hint per moved date (T04), ex and payment day (T05) and a failing source (T14). Keeps images for review.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class EventCalendarViewTest {
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter INPUT = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final String EARNINGS = """
            Ticker\tCompany\tSector\tIndustry\tMarket Cap\tEarnings
            TESTS\tKlein AG\tTechnologie\tTestbranche\t5B\tJan 20, 2027/a
            TESTA\tTest AG\tTechnologie\tTestbranche\t38.25B\tJan 20, 2027/a
            TESTL\tGross AG\tTechnologie\tTestbranche\t90B\tJan 21, 2027/b
            TESTX\tAndere AG\tEnergie\tAndere Branche\t50B\tJan 19, 2027
            TESTY\tOhne Jahr AG\tEnergie\tAndere Branche\t1B\tJan 05/b
            """;
    private static final String DIVIDENDS = """
            Symbol,Company,Ex-Dividend Date,Payment Date,Dividend,Currency
            TESTA,Test AG,01/19/2027,01/22/2027,0.50,USD
            """;
    private static final String ECONOMIC = """
            Datum;Zeit;Land;Ereignis;Periode;Vorher;Konsens;Ist
            20.01.2027;08:30;US;Testindex;Dez;3,1%;3,0%;
            """;

    private final Stage[] stage = new Stage[1];
    private Instant now = ZonedDateTime.of(2027, 1, 18, 12, 0, 0, 0, BERLIN).toInstant();
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };

    /** A Berlin wall-clock moment as the user would type it in the local zone of the machine. */
    private static String local(int day, int hour, int minute) {
        return INPUT.format(ZonedDateTime.of(2027, 1, day, hour, minute, 0, 0, BERLIN).withZoneSameInstant(ZoneId.systemDefault()));
    }

    @Test void importsFiltersChecksTheHoldingPeriodAndSurvivesAFailingSource(@TempDir Path home) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        ExecutorService worker = Executors.newCachedThreadPool();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { }
            @Override public boolean isConnected() { return false; }
            @Override public void close() { }
        };
        AccountDataPort accounts = new AccountDataPort() {
            @Override public List<AccountId> accounts() { return List.of(); }
            @Override public com.aresstack.aitrader.domain.AccountPortfolio portfolio(AccountId account) { return null; }
            @Override public List<com.aresstack.aitrader.domain.AccountCash> cash(AccountId account) { return List.of(); }
        };
        MarketOverview overview = new MarketOverview(query -> List.of(), i -> List.of(), null, null, List::of);
        Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        DesktopContext[] context = new DesktopContext[1];
        FxPerspectives[] fx = new FxPerspectives[1];
        EventCalendar calendar = new EventCalendar(clock, new JsonEventStore(home.resolve("events").resolve("calendar.json")));
        calendar.registerGroup("Screener-Treffer", () -> Set.of("TESTL", "TESTX"));
        EventWatch watch = new EventWatch(calendar);
        try {
            onFx(() -> {
                ConnectionController connection = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                fx[0] = new FxPerspectives(perspectives, bus);
                context[0] = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists,
                        new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), worker);
                return null;
            });
            EventCalendarView view = onFx(() -> {
                EventCalendarView created = new EventCalendarView(context[0], fx[0].active(), calendar, watch);
                show(created, Theme.DARK, 1180, 520);
                return created;
            });
            onFx(() -> {
                assertTrue(table(view).getItems().isEmpty(), "an empty calendar shows no rows");
                assertTrue(text(view, ".event-hint").contains("kein Beleg für einen ereignisfreien Tag"), "missing coverage is named");

                // Import of the three calendars.
                var zone = MarketSession.NEW_YORK;
                assertTrue(view.importTable(EARNINGS, new EventTableImport.Request(EventTableImport.Table.EARNINGS, "Testimport", "", zone, null, now)).ok());
                assertTrue(view.importTable(DIVIDENDS, new EventTableImport.Request(EventTableImport.Table.DIVIDENDS, "Testimport", "", zone, null, now)).ok());
                assertTrue(view.importTable(ECONOMIC, new EventTableImport.Request(EventTableImport.Table.ECONOMIC, "Testimport", "", zone, null, now)).ok());
                assertFalse(view.importTable("nur eine Zeile", new EventTableImport.Request(EventTableImport.Table.EARNINGS, "Kaputt", "", zone, null, now)).ok());
                assertTrue(text(view, ".event-hint").contains("Kaputt"), "a refused table is reported: " + text(view, ".event-hint"));

                // The coming week: by day, within a day the larger company first; the undated row never appears as a date.
                assertEquals(List.of("TESTX", "TESTA", "TESTA", "TESTS", "US", "TESTL", "TESTA"), symbols(table(view)));
                assertEquals(List.of("Ex-Dividende", "Dividendenzahlung"), table(view).getItems().stream()
                        .filter(row -> row.entry().kind().dividend()).map(row -> row.entry().kind().label()).toList(), "T05: ex day and payment day are two rows");
                view.applyCss();
                view.layout();
                UiPreview.write(view, "events-week-dark.png");

                // Kinds.
                toggle(view, "#events-kind-dividends").setSelected(false);
                toggle(view, "#events-kind-economic").setSelected(false);
                assertEquals(List.of("TESTX", "TESTA", "TESTS", "TESTL"), symbols(table(view)));
                // Today only.
                toggle(view, "#events-today").setSelected(true);
                assertTrue(table(view).getItems().isEmpty());
                toggle(view, "#events-week").setSelected(true);

                // Scopes: industry, a named list, the selected security with its peers apart.
                scope(view).setValue("Branche: Testbranche");
                assertEquals(List.of("TESTA", "TESTS", "TESTL"), symbols(table(view)));
                scope(view).setValue("Liste: Screener-Treffer");
                assertEquals(List.of("TESTX", "TESTL"), symbols(table(view)));
                view.show(new Instrument("TESTA", "Test AG", "NYS", "USD", "", "", null, List.of(), "TESTA", "Aktie"));
                scope(view).setValue("Ausgewählter Wert");
                assertEquals(List.of("TESTA"), symbols(table(view)));
                assertTrue(view.lookup("#events-peers").getParent().isVisible(), "peers are shown apart from the own dates");
                assertEquals(List.of("TESTS", "TESTL"), symbols(peers(view)));
                assertTrue(text(view, ".event-hint").contains("Nächster Bericht: Mi. 20.01.2027") || text(view, ".event-hint").contains("Nächster Bericht: Mi 20.01.2027"),
                        text(view, ".event-hint"));

                // T03: the report comes after the US close on the 20th.
                field(view, "#events-entry").setText(local(18, 16, 0));
                field(view, "#events-exit-from").setText(local(19, 21, 30));
                assertEquals(List.of("außerhalb"), exposures(table(view)), "exit the evening before");
                field(view, "#events-exit-from").setText(local(20, 20, 0));
                field(view, "#events-exit-to").setText(local(20, 23, 0));
                assertEquals(List.of("möglicherweise"), exposures(table(view)), "an unclear exit the same evening stays uncertain");
                field(view, "#events-exit-from").setText(local(21, 16, 0));
                field(view, "#events-exit-to").setText("");
                assertEquals(List.of("innerhalb"), exposures(table(view)), "held over the night of the report");
                view.applyCss();
                view.layout();
                UiPreview.write(view, "events-selected-holding-dark.png");
                return null;
            });

            // T04: the source moves the date; the same observation arrives twice.
            now = ZonedDateTime.of(2027, 1, 19, 9, 0, 0, 0, BERLIN).toInstant();
            MarketEvent moved = MarketEvent.earnings(EventSubject.ofSymbol("TESTA"), EventTiming.us(LocalDate.of(2027, 1, 22), MarketPhase.AFTER_CLOSE),
                    EventStatus.UNKNOWN, EventSource.of("Testimport", now));
            calendar.record(List.of(moved));
            calendar.record(List.of(moved));
            awaitTrue(() -> onFx(() -> !((Pane) view.lookup("#events-notices")).getChildren().isEmpty()));
            onFx(() -> {
                Pane notices = (Pane) view.lookup("#events-notices");
                assertEquals(1, notices.getChildren().size(), "T04: one hint for one moved date");
                String hint = ((Label) ((Pane) notices.getChildren().get(0)).getChildren().get(0)).getText();
                assertTrue(hint.contains("verschoben von 20.01.2027 auf 22.01.2027") && hint.contains("außerhalb") && hint.contains("sperrt keine Order"), hint);
                assertEquals(List.of("außerhalb"), exposures(table(view)));
                assertTrue(table(view).getItems().get(0).entry().rescheduled());
                assertEquals(LocalDate.of(2027, 1, 20), watch.original(watchId(view)).orElseThrow().events().stream()
                        .filter(item -> item.kind().earnings()).findFirst().orElseThrow().timing().date(), "the original assessment keeps the old date");
                view.applyCss();
                view.layout();
                UiPreview.write(view, "events-postponed-dark.png");
                return null;
            });

            // T14: a source that fails leaves the list and the rest of the view usable.
            calendar.addSource(new EventCalendarSource() {
                @Override public String name() { return "Finviz"; }
                @Override public EventFeed load(EventQuery query) { throw new IllegalStateException("Modul nicht erreichbar"); }
            });
            onFx(() -> {
                ((javafx.scene.control.Button) view.lookup("#events-refresh")).fire();
                return null;
            });
            awaitTrue(() -> onFx(() -> text(view, ".event-hint").contains("Finviz: Abruf fehlgeschlagen")));
            onFx(() -> {
                assertEquals(List.of("TESTA"), symbols(table(view)), "the earlier state stays");
                scope(view).setValue("Gesamtmarkt");
                assertEquals(List.of("TESTX", "TESTS", "TESTL", "TESTA"), symbols(table(view)), "the view keeps working");
                stage[0].close();
                view.close();
                return null;
            });

            // A connected source is asked on opening and again for every other period, without a button;
            // an answer without news is no warning.
            List<EventQuery> asked = new java.util.concurrent.CopyOnWriteArrayList<>();
            EventCalendar supplied = new EventCalendar(clock);
            supplied.addSource(new EventCalendarSource() {
                @Override public String name() { return "Finviz"; }
                @Override public EventFeed load(EventQuery query) {
                    asked.add(query);
                    return new EventFeed(List.of(), List.of(), List.of(), true, false);
                }
            });
            EventCalendarView suppliedView = onFx(() -> new EventCalendarView(context[0], fx[0].active(), supplied, new EventWatch(supplied)));
            awaitTrue(() -> !asked.isEmpty());
            LocalDate first = LocalDate.now(clock).plusDays(10);
            onFx(() -> {
                suppliedView.setRange(first, first.plusDays(5));
                return null;
            });
            awaitTrue(() -> asked.stream().anyMatch(query -> query.from().equals(first) && query.to().equals(first.plusDays(5))));
            awaitTrue(() -> onFx(() -> supplied.sourceState("Finviz").map(state -> !state.warning()).orElse(false)));
            onFx(() -> {
                assertFalse(text(suppliedView, ".event-hint").contains("Finviz"), text(suppliedView, ".event-hint"));
                suppliedView.close();
                return null;
            });

            // Both themes with the synthetic demo source, read without anyone asking.
            for (Theme theme : Theme.values()) {
                EventCalendar demo = new EventCalendar(clock);
                demo.addSource(new DemoEventCalendar(clock));
                EventWatch demoWatch = new EventWatch(demo);
                EventCalendarView demoView = onFx(() -> {
                    EventCalendarView created = new EventCalendarView(context[0], fx[0].active(), demo, demoWatch);
                    show(created, theme, 1180, 560);
                    return created;
                });
                awaitTrue(() -> onFx(() -> table(demoView).getItems().size() >= 8));
                onFx(() -> {
                    // A company of the demo week in whose industry others report as well.
                    LocalDate monday = LocalDate.now(clock).plusDays(7);
                    table(demoView).getSelectionModel().select(table(demoView).getItems().stream().filter(row -> row.entry().kind().earnings()
                            && !demo.peerEarnings(row.entry().subject(), LocalDate.now(clock), monday.minusDays(1)).isEmpty()).findFirst().orElseThrow());
                    assertFalse(symbols(peers(demoView)).isEmpty());
                    demoView.applyCss();
                    demoView.layout();
                    UiPreview.write(demoView, "events-demo-" + (theme == Theme.DARK ? "dark" : "metal") + ".png");
                    stage[0].close();
                    demoView.close();
                    return null;
                });
            }

            // Installed as a feature: the services, the panel (also a tab of the market overview) and the briefing section.
            // In the demo mode, so that nobody outside is asked.
            System.setProperty("aitrader.events", "demo");
            onFx(() -> {
                var views = new demo.ui.fx.research.ResearchViews();
                var services = new com.aresstack.aitrader.application.research.ResearchServices();
                var environment = com.aresstack.aitrader.application.trading.desk.TradingEnvironment.forTest(
                        com.aresstack.aitrader.domain.trading.TradingMode.values()[0], clock);
                EventsFeature.install(new demo.ui.fx.research.ResearchSetup(environment, home.resolve("research"), context[0], null, services, views));
                EventCalendar shared = services.find(EventCalendar.class).orElseThrow();
                assertTrue(services.find(EventWatch.class).isPresent());
                assertTrue(shared.groupNames().contains(EventsFeature.POSITIONS));
                assertEquals(List.of(com.aresstack.aitrader.application.workspace.PanelKind.EVENT_CALENDAR), views.overviewTabs());
                shared.record(List.of(MarketEvent.earnings(EventSubject.ofSymbol("TESTA"), EventTiming.us(LocalDate.of(2027, 1, 22), MarketPhase.AFTER_CLOSE),
                        EventStatus.UNKNOWN, EventSource.of("Testimport", now))));
                var panel = views.panel(com.aresstack.aitrader.application.workspace.PanelKind.EVENT_CALENDAR).orElseThrow()
                        .create(null, context[0], fx[0].active());
                assertEquals("Ereigniskalender", panel.title().getValue());
                assertFalse(panel.needsInstrument());
                panel.close();
                var section = views.sections().get(0).builder().create(context[0], fx[0].active());
                Instrument stock = new Instrument("TESTA", "Test AG", "NYS", "USD", "", "", null, List.of(), "TESTA", "Aktie");
                section.show(new com.aresstack.aitrader.application.workspace.Selection(stock, null));
                assertEquals(List.of("TESTA"), symbols(table((EventCalendarView) section.node())), "the briefing section shows the stock's own events");
                section.close();
                EventCalendarHome.use(new EventCalendar(Clock.systemDefaultZone()));
                return null;
            });
        } finally {
            System.clearProperty("aitrader.events");
            onFx(() -> {
                if (fx[0] != null) fx[0].close();
                return null;
            });
            perspectives.close();
            worker.shutdownNow();
            // A window that has just closed may still be saving into the folder that is about to be deleted.
            worker.awaitTermination(10, TimeUnit.SECONDS);
        }
    }

    private static String watchId(EventCalendarView view) {
        return "kalender-" + System.identityHashCode(view);
    }

    @SuppressWarnings("unchecked")
    private static TableView<EventCalendarView.Row> table(EventCalendarView view) {
        return (TableView<EventCalendarView.Row>) view.lookup("#events-table");
    }

    @SuppressWarnings("unchecked")
    private static TableView<EventCalendarView.Row> peers(EventCalendarView view) {
        return (TableView<EventCalendarView.Row>) view.lookup("#events-peers");
    }

    @SuppressWarnings("unchecked")
    private static ComboBox<String> scope(EventCalendarView view) {
        return (ComboBox<String>) view.lookup("#events-scope");
    }

    private static ToggleButton toggle(EventCalendarView view, String id) {
        return (ToggleButton) view.lookup(id);
    }

    private static TextField field(EventCalendarView view, String id) {
        return (TextField) view.lookup(id);
    }

    private static String text(EventCalendarView view, String selector) {
        Node node = view.lookup(selector);
        return node instanceof Label label && label.isVisible() ? label.getText() : "";
    }

    private static List<String> symbols(TableView<EventCalendarView.Row> table) {
        return table.getItems().stream().map(row -> row.entry().subject().company() ? row.entry().subject().symbol() : row.entry().subject().country()).toList();
    }

    private static List<String> exposures(TableView<EventCalendarView.Row> table) {
        return table.getItems().stream().filter(row -> row.entry().kind().earnings()).map(row -> row.exposure() == null ? "" : row.exposure().label()).toList();
    }

    private void show(Parent root, Theme theme, double width, double height) {
        stage[0] = new Stage();
        Scene scene = new Scene(root, width, height);
        theme.apply(scene);
        stage[0].setScene(scene);
        stage[0].show();
        root.applyCss();
        root.layout();
    }

    private static void awaitTrue(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 15_000;
        while (!condition.call()) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("condition not met in time");
            Thread.sleep(50);
        }
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }
}
