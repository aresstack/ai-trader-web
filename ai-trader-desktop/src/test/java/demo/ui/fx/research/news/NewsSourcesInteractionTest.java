package demo.ui.fx.research.news;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.ReadNewsArticle;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.NewsViewFilter;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.application.port.BrokerSessionPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsKind;
import com.aresstack.aitrader.domain.news.NewsLink;
import demo.ui.fx.LiveNewsView;
import demo.ui.fx.connection.ConnectionController;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * The news window with a synthetic additional source: one article through two sources (T06), the
 * source filters, a copied list, and an outage of the additional source (T14) and of the broker
 * feed (T07). All publishers, titles and addresses are invented.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class NewsSourcesInteractionTest {
    private final Instant now = Instant.now();
    private volatile boolean sourceDown;
    private volatile boolean brokerDown;

    private ExternalNewsItem item(String title, String publisher, String url, NewsLink link) {
        return new ExternalNewsItem("testfeed", NewsKind.NEWS, title, publisher, "en", url, now.minusSeconds(60), null, now, List.of(link));
    }

    @Test void mergedListFiltersProofsAndOutages() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        List<NewsHeadline> snapshot = List.of(
                new NewsHeadline("c1", now.minusSeconds(120), "Demo Corp raises outlook for the year", "TESTWIRE", List.of("DEMO1"), List.of()),
                new NewsHeadline("c2", now.minusSeconds(7_200), "Synthetische Marktmeldung", "TESTWIRE", List.of(), List.of()));
        ExternalNewsPort source = new ExternalNewsPort() {
            @Override public String provider() { return "testfeed"; }
            @Override public String label() { return "Testfeed"; }
            @Override public List<ExternalNewsItem> marketNews(Instant at) {
                if (sourceDown) throw new IllegalStateException("Testquelle ausgefallen");
                return List.of(item("Synthetic market wrap of the day", "Example Daily", "https://daily.example.test/wrap", NewsLink.market()));
            }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant at) {
                if (sourceDown) throw new IllegalStateException("Testquelle ausgefallen");
                return List.of(
                        item("Demo Corp raises outlook for the year", "TESTWIRE", "https://wire.example.test/a?utm_source=x", NewsLink.company(symbol, true)),
                        item("Demo Corp names a new finance chief", "Example Daily", "https://daily.example.test/cfo", NewsLink.company(symbol, true)));
            }
        };
        CombinedNews combined = new CombinedNews(source, null, instrument -> new SymbolMatch("DEMO", true, "Test"),
                Clock.systemUTC(), Duration.ZERO);
        AtomicBoolean connected = new AtomicBoolean();
        BrokerSessionPort broker = new BrokerSessionPort() {
            @Override public void connect() { connected.set(true); }
            @Override public boolean isConnected() { return connected.get(); }
            @Override public void close() { connected.set(false); }
        };
        LiveNews feed = new LiveNews(() -> {
            if (brokerDown) throw new IllegalStateException("Feed getrennt");
            return snapshot;
        });
        ConnectionController[] connection = new ConnectionController[1];
        LiveNewsView[] view = new LiveNewsView[1];
        Stage[] stage = new Stage[1];
        List<String> opened = new ArrayList<>();
        try {
            onFx(() -> {
                connection[0] = new ConnectionController(broker);
                view[0] = new LiveNewsView(feed, new ReadNewsArticle(id -> "synthetic body"), connection[0], combined);
                view[0].setInstrumentFilter(new Instrument("DEMO1", "Demo Corp", "TST", "USD"));
                stage[0] = new Stage();
                stage[0].setScene(new Scene(view[0], 1100, 600));
                stage[0].show();
                connection[0].connect();
                return null;
            });
            await(() -> view[0].combined() != null && view[0].combined().entries().size() == 4);
            onFx(() -> {
                // T06: the article both sources carry is one row with both proofs; the other reports stay.
                assertEquals(4, table(view[0]).getItems().size(), "two broker rows, one shared, two only in the additional source");
                var shared = view[0].combined().entry("c1").orElseThrow();
                assertEquals(2, shared.evidence().size());
                assertNotNull(view[0].lookup("#news-origin"), "source filter is offered");
                view[0].setOrigin(NewsViewFilter.Origin.COMDIRECT);
                assertEquals(2, table(view[0]).getItems().size());
                view[0].setOrigin(NewsViewFilter.Origin.ADDITIONAL);
                assertEquals(2, table(view[0]).getItems().size());
                assertTrue(table(view[0]).getItems().stream().noneMatch(row -> row.id().equals("c1")));

                // Selecting an article of the additional source shows its link to the publisher instead of a broker text.
                NewsHeadline external = table(view[0]).getItems().stream()
                        .filter(row -> row.headline().contains("finance chief")).findFirst().orElseThrow();
                table(view[0]).getSelectionModel().select(external);
                view[0].applyCss();
                NewsSourcesPane pane = (NewsSourcesPane) view[0].lookup("#news-sources");
                pane.setOpener(opened::add);
                Hyperlink link = (Hyperlink) pane.getChildren().stream().filter(Hyperlink.class::isInstance).findFirst().orElseThrow();
                link.fire();
                assertEquals(List.of("https://daily.example.test/cfo"), opened, "the article opens at the publisher");

                // With the instrument filter only its articles show; market news are switched on separately.
                view[0].setOrigin(NewsViewFilter.Origin.ALL);
                view[0].setOnlySelectedInstrument(true);
                assertEquals(2, table(view[0]).getItems().size());
                view[0].setWithMarketNews(true);
                assertEquals(3, table(view[0]).getItems().size());
                view[0].setOnlySelectedInstrument(false);
                return null;
            });

            // T14: the additional source fails; the broker headlines stay, its last valid list is marked as such.
            sourceDown = true;
            onFx(() -> { view[0].refresh(); return null; });
            await(() -> view[0].combined() != null && view[0].combined().externalState().status()
                    == com.aresstack.aitrader.application.news.NewsSourceState.Status.STALE);
            onFx(() -> {
                assertTrue(table(view[0]).getItems().stream().map(NewsHeadline::id).toList().containsAll(List.of("c1", "c2")));
                assertTrue(status(view[0]).contains("Testquelle ausgefallen"), status(view[0]));
                assertTrue(status(view[0]).contains("letzter gültiger Stand"), status(view[0]));
                view[0].setOrigin(NewsViewFilter.Origin.COMDIRECT);
                assertEquals(2, table(view[0]).getItems().size(), "the broker view works as before");
                view[0].setOrigin(NewsViewFilter.Origin.ALL);
                return null;
            });

            // The user set the source up elsewhere, e.g. a key: its reports come without a click in this window.
            sourceDown = false;
            MarketIntel.get().sourcesChanged();
            await(() -> view[0].combined().externalState().status()
                    == com.aresstack.aitrader.application.news.NewsSourceState.Status.OK);

            // T07: the broker feed fails; nothing of the additional source is called additional.
            brokerDown = true;
            onFx(() -> { view[0].refresh(); return null; });
            await(() -> view[0].combined() != null && view[0].combined().comparison().source(com.aresstack.aitrader.application.news.NewsMerger.COMDIRECT).failed());
            onFx(() -> {
                assertEquals(0, view[0].combined().comparison().source("testfeed").additional());
                assertTrue(status(view[0]).contains("Abgleich unvollständig"), status(view[0]));
                assertEquals(3, table(view[0]).getItems().size(), "the additional source stays readable");
                view[0].close();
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

    private static String status(LiveNewsView view) {
        return ((Label) view.getBottom()).getText();
    }

    private static void await(Callable<Boolean> condition) throws Exception {
        long deadline = System.currentTimeMillis() + 8000;
        while (System.currentTimeMillis() < deadline) {
            if (onFx(condition)) return;
            Thread.sleep(50);
        }
        fail("Bedingung nicht erreicht");
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(8, TimeUnit.SECONDS);
    }
}
