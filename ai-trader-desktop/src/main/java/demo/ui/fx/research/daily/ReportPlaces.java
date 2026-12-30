package demo.ui.fx.research.daily;

import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.domain.briefing.daily.DailyFact;
import com.aresstack.aitrader.domain.briefing.daily.DailyPlace;
import demo.ui.fx.present.Setting;
import demo.ui.fx.present.Stagehand;
import javafx.application.Platform;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Supplier;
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
    private final Supplier<Set<String>> windows;
    private DailyPlace shown;
    /** The window the reading has brought along; null when it showed one that was there anyway. */
    private String along;

    /** @param windows ids of all windows that are open; asked on the JavaFX thread */
    ReportPlaces(Supplier<Set<String>> windows) {
        this.windows = windows;
    }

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

    /**
     * Shows the window while somebody listens; the last wish counts, and the same place is not opened twice in a row. The
     * window comes and goes with the sentences: one that was brought along makes room for the next one, so that a report
     * about ten securities does not leave ten charts behind.
     */
    void follow(DailyFact fact) {
        next.set(fact);
        run(() -> {
            DailyFact wish = next.getAndSet(null);
            if (wish == null || wish.place().equals(shown)) return;
            try {
                accompany(wish);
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

    private void accompany(DailyFact fact) {
        Stagehand hands = Stagehand.get();
        PanelKind kind = kind(fact.place().window());
        if (along != null && !open().contains(along)) along = null;
        if (along != null && kind.instrumentBound() && hands.title(along).equals(kind.label())) {
            hands.set(along, Setting.INSTRUMENT, fact.place().what());
            bring(fact);
            return;
        }
        if (along != null) hands.close(along);
        along = null;
        Set<String> before = open();
        String window = bring(fact);
        if (!before.contains(window)) along = window;
    }

    private Set<String> open() {
        CompletableFuture<Set<String>> asked = new CompletableFuture<>();
        Platform.runLater(() -> asked.complete(Set.copyOf(windows.get())));
        return asked.join();
    }

    /** @return the id of the window */
    private static String bring(DailyFact fact) {
        Stagehand hands = Stagehand.get();
        PanelKind kind = kind(fact.place().window());
        String window = hands.open(kind.label(), kind.instrumentBound() ? fact.place().what() : "");
        // On the globe and in the calendar the thing itself is a line in a list.
        if (kind != PanelKind.WORLD && kind != PanelKind.EVENT_CALENDAR || fact.subject().isEmpty()) return window;
        try {
            hands.select(window, fact.subject(), null);
        } catch (RuntimeException notListed) {
            LOG.log(Level.FINE, "Der Eintrag steht dort nicht in der Liste.", notListed);
        }
        return window;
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
