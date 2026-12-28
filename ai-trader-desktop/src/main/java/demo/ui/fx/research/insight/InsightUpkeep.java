package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.Insights;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps the partial reports of open hypotheses current while the application runs, when the user switched that
 * on. A round starts shortly after the start and then every hour; it computes only what is outdated and never
 * asks a language model. Off unless switched on, because a round reads prices and news in the background.
 */
public final class InsightUpkeep implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(InsightUpkeep.class.getName());

    private final Insights insights;
    private final Path file;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "insight-upkeep");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean on;

    /** @param file holds {@code on} or {@code off}; missing means off */
    InsightUpkeep(Insights insights, Path file) {
        this.insights = insights;
        this.file = file;
        try {
            on = Files.exists(file) && "on".equals(Files.readString(file, StandardCharsets.UTF_8).strip());
        } catch (IOException unreadable) {
            on = false;
        }
        timer.scheduleWithFixedDelay(this::round, 2, 60, TimeUnit.MINUTES);
    }

    public boolean on() {
        return on;
    }

    /** Switches the rounds on or off and remembers it; switching on starts a round at once. */
    public void set(boolean wanted) {
        on = wanted;
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, wanted ? "on" : "off", StandardCharsets.UTF_8);
        } catch (IOException failure) {
            LOG.log(Level.WARNING, "Die Wahl zur automatischen Aktualisierung wurde nicht gespeichert.", failure);
        }
        if (wanted) timer.execute(this::round);
    }

    private void round() {
        if (!on) return;
        try {
            insights.upkeep();
        } catch (RuntimeException failure) {
            // The next round tries again; the window shows the reports as outdated meanwhile.
            LOG.log(Level.WARNING, "Die Berichte wurden nicht automatisch aktualisiert.", failure);
        }
    }

    @Override public void close() {
        timer.shutdownNow();
    }
}
