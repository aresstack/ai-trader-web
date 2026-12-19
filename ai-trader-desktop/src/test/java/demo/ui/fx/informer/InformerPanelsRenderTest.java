package demo.ui.fx.informer;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.AccountDataPort;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.application.workspace.Perspectives;
import com.aresstack.aitrader.application.workspace.WorkspaceCommandBus;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.finder.FinderKind;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.account.AccountOverviewController;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.ui.CollapsibleSearchMask;
import demo.ui.fx.ui.SearchField;
import demo.ui.fx.watchlist.LocalWatchlistStore;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxPerspectives;
import demo.ui.fx.workspace.JsonWorkspaceStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.TableView;
import javafx.scene.control.ToggleButton;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Render the company, analyst and finder views with fixture data in both themes and keep the images for review. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InformerPanelsRenderTest {
    private final Stage[] stage = new Stage[1];

    @Test void rendersCompanyAnalystsAndFindersInBothThemes(@TempDir Path home) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        ExecutorService worker = Executors.newCachedThreadPool();
        Instrument instrument = new Instrument("BSP", "Beispiel SE", "ETR", "EUR", InformerFixtures.ISIN, "000001", null, List.of("ETR"), "BSP", "Aktie");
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
        MarketOverview overview = new MarketOverview(query -> List.of(instrument), i -> List.of(), null, null, List::of);
        Watchlists watchlists = new Watchlists(new LocalWatchlistStore(home.resolve("watchlists.xml")));
        Perspectives perspectives = new Perspectives(new JsonWorkspaceStore(home.resolve("perspectives.json")));
        perspectives.load();
        DesktopContext[] context = new DesktopContext[1];
        FxPerspectives[] fx = new FxPerspectives[1];
        try {
            onFx(() -> {
                ConnectionController connection = new ConnectionController(broker);
                var bus = new WorkspaceCommandBus(perspectives, overview, ListingPreference.first(), watchlists, null, worker);
                fx[0] = new FxPerspectives(perspectives, bus);
                context[0] = new DesktopContext(overview, new LiveNews(List::of), new ReadNewsArticle(id -> ""), watchlists,
                        new AccountOverviewController(accounts, connection), connection, ListingPreference.first(), worker, null,
                        InformerFixtures.securityInformation(home), InformerFixtures.derivativeFinder());
                return null;
            });
            for (Theme theme : Theme.values()) {
                String suffix = theme == Theme.DARK ? "dark" : "metal";
                CompanyView company = onFx(() -> {
                    CompanyView view = new CompanyView(context[0]);
                    view.show(instrument);
                    show(view, theme, 640, 420);
                    UiPreview.write(view, "company-profile-" + suffix + ".png");
                    return view;
                });
                for (String section : List.of("balance", "dividends", "forecast")) {
                    onFx(() -> {
                        ((ToggleButton) company.lookup("#company-" + section)).setSelected(true);
                        company.applyCss();
                        company.layout();
                        UiPreview.write(company, "company-" + section + "-" + suffix + ".png");
                        return null;
                    });
                }
                onFx(() -> {
                    assertNotNull(company.lookup("#company-forecast-table"), "forecast table from the customer session");
                    ((ToggleButton) company.lookup("#company-balance")).setSelected(true);
                    company.applyCss();
                    company.layout();
                    assertEquals(8, ((TableView<?>) company.lookup("#company-balance-table")).getItems().size(), "one row per provider label");
                    stage[0].close();
                    company.close();
                    return null;
                });

                AnalystView analysts = onFx(() -> {
                    AnalystView view = new AnalystView(context[0]);
                    view.show(instrument);
                    show(view, theme, 640, 400);
                    assertNotNull(view.lookup("#analyst-ratings"), "ratings table rendered");
                    UiPreview.write(view, "analysts-" + suffix + ".png");
                    stage[0].close();
                    view.close();
                    return view;
                });
                assertNotNull(analysts);

                for (FinderKind kind : FinderKind.values()) {
                    DerivativeFinderView finder = onFx(() -> {
                        DerivativeFinderView view = new DerivativeFinderView(kind, context[0], fx[0].active());
                        show(view, theme, 980, 520);
                        return view;
                    });
                    awaitTrue(() -> onFx(() -> finder.lookup("#finder-search") != null && !finder.lookupAll(".check-box").isEmpty()));
                    onFx(() -> {
                        finder.followSelection(instrument);
                        return null;
                    });
                    awaitTrue(() -> onFx(() -> ((SearchField) finder.lookup("#finder-underlying")).getText().equals("BEISPIEL SE")));
                    onFx(() -> {
                        ((Button) finder.lookup("#finder-search")).fire();
                        return null;
                    });
                    awaitTrue(() -> onFx(() -> ((TableView<?>) finder.lookup("#finder-results")).getItems().size() == 20
                            && ((javafx.scene.control.Label) finder.lookup("#finder-status")).getText().contains("Treffern")));
                    // The search with hits folds the mask to one line; the table gets the room.
                    String name = kind == FinderKind.WARRANTS ? "warrants" : "certificates";
                    onFx(() -> {
                        DerivativeSearchView search = finder.activeSearch();
                        CollapsibleSearchMask mask = search.searchMask();
                        assertFalse(mask.isExpanded(), "the mask folds once hits are shown");
                        assertFalse(shown(finder.lookup("#finder-search")), "the folded mask hides the form");
                        assertTrue(mask.summaryText().contains("BEISPIEL SE"), "the folded line names the underlying: " + mask.summaryText());
                        finder.applyCss();
                        finder.layout();
                        UiPreview.write(finder, "finder-" + name + "-" + suffix + ".png");
                        double foldedTableHeight = finder.lookup("#finder-results").getBoundsInLocal().getHeight();
                        java.util.Map<String, String> criteria = search.criteria();
                        // Opening by the summary line shows the unchanged fields and keeps the result; nothing is searched.
                        int searches = InformerFixtures.searchCount();
                        Node header = finder.lookup("#search-mask-header");
                        header.fireEvent(new javafx.scene.input.MouseEvent(javafx.scene.input.MouseEvent.MOUSE_CLICKED, 5, 5, 5, 5,
                                javafx.scene.input.MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, false, null));
                        assertTrue(mask.isExpanded(), "a click on the summary line opens the mask");
                        assertTrue(shown(finder.lookup("#finder-search")), "the open mask shows the form");
                        assertEquals(criteria, search.criteria(), "opening keeps every value");
                        assertEquals(20, ((TableView<?>) finder.lookup("#finder-results")).getItems().size(), "opening keeps the hits");
                        finder.applyCss();
                        finder.layout();
                        assertTrue(finder.lookup("#finder-results").getBoundsInLocal().getHeight() < foldedTableHeight, "the folded mask frees room for the table");
                        UiPreview.write(finder, "finder-" + name + "-open-" + suffix + ".png");
                        ((Button) finder.lookup("#search-mask-toggle")).fire();
                        assertFalse(mask.isExpanded(), "the chevron folds it again");
                        assertEquals(searches, InformerFixtures.searchCount(), "folding never searches");
                        return null;
                    });
                    // A second tab starts with the saved defaults; the first tab keeps its result.
                    onFx(() -> {
                        FinderDefaults.get().save(kind, finder.activeSearch() == null ? "" : kind == FinderKind.CERTIFICATES ? "HEBEL" : "",
                                java.util.Map.of("ID_GROUP_ISSUER", "54101", "DATE_TIME_MATURITY_FROM", "Range_3M"));
                        return null;
                    });
                    DerivativeSearchView second = onFx(finder::addSearch);
                    assertEquals(2, finder.searchCount(), "two searches side by side");
                    awaitTrue(() -> onFx(() -> second.criteria().containsKey("ID_GROUP_ISSUER")));
                    onFx(() -> {
                        assertEquals("54101", second.criteria().get("ID_GROUP_ISSUER"), "the stored issuer is preset");
                        assertEquals("Range_3M", second.criteria().get("DATE_TIME_MATURITY_FROM"));
                        assertTrue(second.searchMask().isExpanded(), "a new search starts with the open mask");
                        assertFalse(finder.searchCount() < 2);
                        finder.applyCss();
                        finder.layout();
                        UiPreview.write(finder, "finder-tabs-" + (kind == FinderKind.WARRANTS ? "warrants" : "certificates") + "-" + suffix + ".png");
                        FinderDefaults.get().clearAll();
                        stage[0].close();
                        finder.close();
                        return null;
                    });
                }
            }
        } finally {
            onFx(() -> {
                if (fx[0] != null) fx[0].close();
                return null;
            });
            perspectives.close();
            worker.shutdownNow();
        }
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

    /** Whether a node and all its parents are visible. */
    private static boolean shown(Node node) {
        for (Node current = node; current != null; current = current.getParent()) if (!current.isVisible()) return false;
        return true;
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
