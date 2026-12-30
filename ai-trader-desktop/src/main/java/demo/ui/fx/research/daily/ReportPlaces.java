package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import demo.ui.fx.present.Stagehand;
import javafx.application.Platform;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/** Brings on screen what a statement of a report is about: the chart, the warrant, the date, the topic on the globe. */
final class ReportPlaces implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(ReportPlaces.class.getName());

    private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Fenster zum Bericht");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicReference<DailyFact> next = new AtomicReference<>();
    private DailyPlace shown;

    /**
     * Opens the window after a click on a statement.
     *
     * @param failed told on the JavaFX thread why it did not open, for the user
     */
    void open(DailyFact fact, Consumer<String> failed) {
        run(() -> {
            try {
                bring(fact);
            } catch (IllegalArgumentException unknown) {
                Platform.runLater(() -> failed.accept(unknown.getMessage()));
            }
        });
    }

    /** Opens the window while somebody listens; the last wish counts, and the same place is not opened twice in a row. */
    void follow(DailyFact fact) {
        next.set(fact);
        run(() -> {
            DailyFact wish = next.getAndSet(null);
            if (wish == null || wish.place().equals(shown)) return;
            try {
                bring(wish);
                shown = wish.place();
            } catch (IllegalArgumentException unknown) {
                // Nobody clicked, so nobody is waiting for it.
                LOG.log(Level.FINE, "Zu diesem Satz gibt es kein Fenster.", unknown);
            }
        });
    }

    private void run(Runnable work) {
        try {
            worker.execute(() -> {
                try {
                    work.run();
                } catch (RuntimeException failure) {
                    LOG.log(Level.WARNING, "Ein Fenster zum Bericht ließ sich nicht öffnen.", failure);
                }
            });
        } catch (RejectedExecutionException closing) {
            // The program ends.
        }
    }

    private static void bring(DailyFact fact) {
        Stagehand hands = Stagehand.get();
        PanelKind kind = kind(fact.place().window());
        String window = hands.open(kind.label(), kind.instrumentBound() ? fact.place().what() : "");
        // On the globe and in the calendar the thing itself is a line in a list.
        if (kind != PanelKind.WORLD && kind != PanelKind.EVENT_CALENDAR || fact.subject().isEmpty()) return;
        try {
            hands.select(window, fact.subject(), null);
        } catch (RuntimeException notListed) {
            LOG.log(Level.FINE, "Der Eintrag steht dort nicht in der Liste.", notListed);
        }
    }

    static PanelKind kind(DailyPlace.Window window) {
        return switch (window) {
            case CHART -> PanelKind.CHART;
            case WORLD -> PanelKind.WORLD;
            case CALENDAR -> PanelKind.EVENT_CALENDAR;
            case NEWS -> PanelKind.NEWS;
            case DEPOT -> PanelKind.PORTFOLIO;
            case IDEAS -> PanelKind.IDEAS;
            // One page about the warrant: its state, its share, and how much time is left.
            case WARRANT -> PanelKind.STOCK_BRIEFING;
        };
    }

    @Override public void close() {
        worker.shutdownNow();
    }
}
