package demo.ui.fx.world;

import com.aresstack.aitrader.application.IndexDirectory;
import com.aresstack.aitrader.application.MarketMap;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.application.workspace.Selection;
import com.aresstack.aitrader.application.world.HeadlinePlaces;
import com.aresstack.aitrader.application.world.MarketCentres;
import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.application.world.WorldSectors;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.research.news.MarketIntel;
import demo.ui.fx.workspace.DesktopContext;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.value.ObservableValue;
import javafx.scene.Node;
import javafx.util.Duration;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;

/** The globe as a workspace panel; it shows the world, not one instrument. */
public final class WorldPanel implements WorkspacePanel {
    /** How far back the news on the globe reaches. */
    private static final java.time.Duration NEWS_PERIOD = java.time.Duration.ofDays(3);

    private final ReadOnlyStringWrapper title = new ReadOnlyStringWrapper(PanelKind.WORLD.label());
    private final GlobeView globe;
    private final Executor worker;
    private final HeadlinePlaces places = HeadlinePlaces.bundled();
    private final AtomicBoolean loading = new AtomicBoolean();
    private final Timeline newsTimer;
    private final IndexDirectory indices;
    private volatile boolean closed;

    public WorldPanel(DesktopContext context) {
        worker = context.worker();
        globe = new GlobeView(MarketCentres.major(), Instant::now, worker);
        // The additional sources are read again every ten minutes at the earliest; asking more often changes nothing.
        newsTimer = new Timeline(new KeyFrame(Duration.minutes(10), event -> loadNews()));
        newsTimer.setCycleCount(Animation.INDEFINITE);
        newsTimer.play();
        loadNews();
        indices = context.indices();
        loadSectors();
    }

    /**
     * Lays the sectors of the collected indexes' companies over the globe as layers. Reading every composition
     * takes a moment, so it happens off the UI thread; without collected indexes the globe has no such layers.
     */
    private void loadSectors() {
        IndexDirectory directory = indices;
        if (directory == null || closed) return;
        worker.execute(() -> {
            try {
                WorldSectors sectors = WorldSectors.of(MarketMap.of(directory.catalog(), directory::composition));
                Platform.runLater(() -> {
                    if (!closed) globe.showSectors(sectors);
                });
            } catch (RuntimeException unreadable) {
                // The globe keeps the layers it has.
            }
        });
    }

    /**
     * Reads the market news of the additional sources and lays them over the globe. They need no broker
     * connection; the broker's own headlines are not on the globe yet.
     */
    private void loadNews() {
        CombinedNews combined = MarketIntel.get().news();
        if (combined == null || closed || !loading.compareAndSet(false, true)) return;
        worker.execute(() -> {
            try {
                WorldNews news = WorldNews.of(
                        combined.combine(List.of(), NewsSourceState.off(""), null).headlines(), places,
                        Instant.now().minus(NEWS_PERIOD));
                Platform.runLater(() -> {
                    if (!closed) globe.showNews(news);
                });
            } catch (RuntimeException unreadable) {
                // The globe keeps what it showed; the news window reports failing sources.
            } finally {
                loading.set(false);
            }
        });
    }

    @Override public Node node() {
        return globe;
    }

    @Override public ObservableValue<String> title() {
        return title.getReadOnlyProperty();
    }

    @Override public boolean needsInstrument() {
        return false;
    }

    @Override public void refresh() {
        globe.refresh();
        loadNews();
        loadSectors();
    }

    @Override public void apply(PanelState state) {
    }

    @Override public void selectionChanged(Selection selection) {
    }

    @Override public void close() {
        closed = true;
        newsTimer.stop();
        globe.close();
    }
}
