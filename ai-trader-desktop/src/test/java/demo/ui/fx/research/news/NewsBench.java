package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Industries;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.ExternalNewsStore;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.news.story.HeadlineReader;
import com.aresstack.aitrader.application.news.story.NewsArchive;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsLook;
import com.aresstack.aitrader.application.news.story.StoryWeight.Stake;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.WorldTopics;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import demo.ui.fx.Theme;
import demo.ui.fx.connection.ConnectionController;
import demo.ui.fx.workspace.DesktopContext;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * The news window with invented companies and headlines and a clock that stands still. Nobody outside is asked: the
 * broker, the additional source and the broker's public pages are lists of the test, and each of them can fail.
 */
final class NewsBench implements AutoCloseable {
    static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    static final String MOTOREN = "DE000DEMO015", PHARMA = "US000DEMO018";
    /** A share the user holds, and one they do not. */
    static final Instrument MOTOREN_SHARE = new Instrument(MOTOREN, "Mustermotoren AG", "", "EUR", MOTOREN, "", BigDecimal.ONE, List.of(), "", "Aktie");
    static final Instrument PHARMA_SHARE = new Instrument(PHARMA, "Sample Pharma Inc.", "", "USD", PHARMA, "", BigDecimal.ONE, List.of(), "", "Aktie");

    final Instant now = Instant.parse("2026-12-30T08:00:00Z");
    final List<NewsHeadline> broker = new CopyOnWriteArrayList<>();
    final List<ExternalNewsItem> outside = new CopyOnWriteArrayList<>();
    final List<List<PublicNews.Headline>> pages = new CopyOnWriteArrayList<>();
    volatile String brokerFailure = "", outsideFailure = "";
    volatile boolean connected;
    final NewsDesk desk;
    final ConnectionController connection;
    final ResearchServices services = new ResearchServices();
    private final ExecutorService worker = Executors.newCachedThreadPool();
    private final List<StoriesView> views = new ArrayList<>();
    private final List<Stage> stages = new ArrayList<>();
    private final DesktopContext context;

    /** @param last when the user last looked at the news; null when never */
    NewsBench(Instant last) throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException running) {
            // Another test has started it.
        }
        LiveNews feed = new LiveNews(() -> {
            if (!brokerFailure.isEmpty()) throw new IllegalStateException(brokerFailure);
            return List.copyOf(broker);
        });
        CombinedNews combined = new CombinedNews(new ExternalNewsPort() {
            @Override public String provider() {
                return "wire";
            }

            @Override public String label() {
                return "Drahtdienst";
            }

            @Override public List<ExternalNewsItem> marketNews(Instant at) {
                if (!outsideFailure.isEmpty()) throw new IllegalStateException(outsideFailure);
                return List.copyOf(outside);
            }

            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) {
                return List.of();
            }
        }, ExternalNewsStore.inMemory(), instrument -> SymbolMatch.none(""), Clock.fixed(now, BERLIN), Duration.ZERO);
        PublicNews site = new PublicNews() {
            @Override public Page about(String isin, Kind kind, int page) {
                return isin.equals(MOTOREN) && page < pages.size() ? new Page(pages.get(page), page + 1 < pages.size()) : new Page(List.of(), false);
            }

            @Override public java.util.Optional<Listing> next(boolean everything) {
                return java.util.Optional.empty();
            }
        };
        Industries industries = Industries.bundled();
        Companies companies = new Companies(List.of(new String[] {MOTOREN, "Mustermotoren AG", "autos", "DE", "DE", "1", "Mustermotoren"},
                new String[] {PHARMA, "Sample Pharma Inc.", "pharma", "US", "US", "1", "Sample Pharma"}), industries);
        desk = new NewsDesk(() -> feed, () -> combined, new HeadlineReader(WorldTopics.bundled(), HeadlinePlaces.bundled(), companies), id -> id, NewsArchive.none(),
                new NewsLook(NewsLook.Store.inMemory(new NewsLook.State(null, last, java.util.Set.of()))), () -> Map.of(MOTOREN, Stake.HELD), NewsInGerman::none,
                Clock.fixed(now, BERLIN), BERLIN).with(site);
        connection = onFx(() -> new ConnectionController(new BrokerSessionPort() {
            @Override public void connect() {
                connected = true;
            }

            @Override public boolean isConnected() {
                return connected;
            }

            @Override public void close() {
                connected = false;
            }
        }));
        services.provide(NewsDesk.class, desk);
        context = new DesktopContext(new MarketOverview(query -> List.of(), i -> List.of(), null, null, List::of), feed, new ReadNewsArticle(id -> "Text zu " + id + ".\n\n" + "Ein erfundener Absatz. ".repeat(400)),
                null, null, connection, ListingPreference.first(), worker, null, null, null, null, null, null, null, null, null, null, services);
    }

    // --- What there is to read -------------------------------------------------------------------

    void headline(String id, String title, Duration ago, String... tags) {
        broker.add(new NewsHeadline(id, now.minus(ago), title, "Agentur", List.of(tags), List.of()));
    }

    void outside(String title, String publisher, Duration ago) {
        outside.add(new ExternalNewsItem("wire", NewsKind.NEWS, title, publisher, "de", "https://demo.invalid/" + outside.size(), now.minus(ago), null, now,
                List.of(NewsLink.market())));
    }

    PublicNews.Headline listed(String id, String title, Duration ago) {
        return new PublicNews.Headline(id, title, now.minus(ago), "https://demo.invalid/inf/news/" + id);
    }

    // --- The window ------------------------------------------------------------------------------

    /** Opens a window of this size once everything there is was read. */
    StoriesView open(double width, double height) throws Exception {
        if (desk.board().loading()) {
            desk.start();
            await("the first reading", () -> !desk.board().loading());
        }
        StoriesView view = onFx(() -> {
            StoriesView created = new StoriesView(context, desk);
            views.add(created);
            Stage stage = new Stage();
            stages.add(stage);
            Scene scene = new Scene(created, width, height);
            Theme.METAL.apply(scene);
            stage.setScene(scene);
            stage.show();
            return created;
        });
        await("the first page", () -> !status(view).isEmpty());
        settle();
        return view;
    }

    /** Waits until what was started is painted. */
    void settle() throws Exception {
        Thread.sleep(250);
        onFx(() -> {
            for (StoriesView view : views) {
                view.applyCss();
                view.layout();
            }
            return null;
        });
    }

    /** The headlines of the list from top to bottom, with the captions between them in brackets. */
    static List<String> rows(StoriesView view) throws Exception {
        return onFx(() -> {
            List<String> rows = new ArrayList<>();
            for (StoryList.Row row : list(view).getItems()) {
                if (!row.caption().isEmpty()) rows.add("[" + row.caption() + "]");
                rows.add(view.shown(row.story()));
            }
            return rows;
        });
    }

    static StoryList list(StoriesView view) {
        return (StoryList) find(view, "#news-list");
    }

    static String status(StoriesView view) throws Exception {
        return onFx(() -> ((Label) view.lookup("#news-status")).getText());
    }

    /** Everything a part of the window says right now, in the order of the screen. */
    static String text(Node part) throws Exception {
        return onFx(() -> {
            StringBuilder text = new StringBuilder();
            text(part, text);
            return text.toString();
        });
    }

    private static void text(Node node, StringBuilder text) {
        if (!node.isVisible()) return;
        if (node instanceof javafx.scene.control.Labeled labeled && labeled.getText() != null && !labeled.getText().isBlank()) text.append(labeled.getText()).append('\n');
        else if (node instanceof javafx.scene.text.Text plain && !(node.getParent() instanceof javafx.scene.control.Labeled)) text.append(plain.getText()).append('\n');
        if (node instanceof javafx.scene.Parent parent) for (Node child : parent.getChildrenUnmodifiable()) text(child, text);
    }

    static Node find(StoriesView view, String id) {
        return view.lookup(id);
    }

    /** A part of the window the user sees; null while it is not there. */
    static Node seen(StoriesView view, String id) throws Exception {
        return onFx(() -> {
            Node node = view.lookup(id);
            for (Node up = node; up != null; up = up.getParent()) if (!up.isVisible()) return null;
            return node;
        });
    }

    void key(StoriesView view, KeyCode code) throws Exception {
        onFx(() -> {
            Node target = list(view) != null && list(view).getParent() != null && seenNow(list(view)) ? list(view) : view.lookup("#news-reader");
            Event.fireEvent(target, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
            return null;
        });
        settle();
    }

    private static boolean seenNow(Node node) {
        return node.getScene() != null && node.isVisible();
    }

    /** Clicks the row with this headline as with the left mouse button. */
    void click(StoriesView view, String title) throws Exception {
        onFx(() -> {
            Node cell = view.lookupAll(".story-cell").stream().filter(one -> one instanceof javafx.scene.control.ListCell<?> row && row.getItem() instanceof StoryList.Row item
                    && !row.isEmpty() && view.shown(item.story()).equals(title)).findFirst().orElseThrow();
            for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
                Event.fireEvent(cell, new MouseEvent(type, 20, 10, 0, 0, MouseButton.PRIMARY, 1, false, false, false, false, type == MouseEvent.MOUSE_PRESSED,
                        false, false, true, false, true, null));
            }
            return null;
        });
        settle();
    }

    static void await(String what, Callable<Boolean> condition) throws Exception {
        long end = System.nanoTime() + Duration.ofSeconds(8).toNanos();
        while (System.nanoTime() < end) {
            if (condition.call()) return;
            Thread.sleep(30);
        }
        fail(what + " did not come");
    }

    static void assertContains(String text, String part) {
        assertTrue(text.contains(part), "»" + part + "« is missing in:\n" + text);
    }

    static <T> T onFx(Callable<T> task) throws Exception {
        if (Platform.isFxApplicationThread()) return task.call();
        FutureTask<T> future = new FutureTask<>(task);
        Platform.runLater(future);
        return future.get(20, TimeUnit.SECONDS);
    }

    @Override public void close() throws Exception {
        onFx(() -> {
            views.forEach(StoriesView::close);
            stages.forEach(Stage::close);
            connection.close();
            return null;
        });
        desk.close();
        worker.shutdown();
    }
}
