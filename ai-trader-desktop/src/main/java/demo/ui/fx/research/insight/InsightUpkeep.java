package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.Criterion;
import com.aresstack.aitrader.application.insight.HypothesisPage;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.domain.insight.Hypothesis;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Keeps the partial reports of open hypotheses current while the application runs, when the user switched that
 * on. A round starts shortly after the start and then every hour; it computes only what is outdated and never
 * asks a language model. Off unless switched on, because a round reads prices and news in the background.
 * What has refuted a hypothesis since the round before is told.
 */
public final class InsightUpkeep implements AutoCloseable {
    private static final Logger LOG = Logger.getLogger(InsightUpkeep.class.getName());

    private final Insights insights;
    private final Path file;
    private final BiConsumer<HypothesisPage, Criterion> refuted;
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "insight-upkeep");
        thread.setDaemon(true);
        return thread;
    });
    private volatile boolean on;

    /**
     * @param file    holds {@code on} or {@code off}; missing means off
     * @param refuted told about every criterion of an open hypothesis that a round has found fulfilled
     */
    InsightUpkeep(Insights insights, Path file, BiConsumer<HypothesisPage, Criterion> refuted) {
        this.insights = insights;
        this.file = file;
        this.refuted = refuted;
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
            upkeep();
        } catch (RuntimeException failure) {
            // The next round tries again; the window shows the reports as outdated meanwhile.
            LOG.log(Level.WARNING, "Die Berichte wurden nicht automatisch aktualisiert.", failure);
        }
    }

    /** One round, whether switched on or not. Blocking. */
    void upkeep() {
        record Met(String hypothesis, String criterion) {
        }
        Set<Met> before = new HashSet<>();
        met((page, criterion) -> before.add(new Met(page.hypothesis().id(), criterion.wording())));
        insights.upkeep();
        met((page, criterion) -> {
            if (before.add(new Met(page.hypothesis().id(), criterion.wording()))) refuted.accept(page, criterion);
        });
    }

    private void met(BiConsumer<HypothesisPage, Criterion> each) {
        for (HypothesisPage page : insights.overview().pages()) {
            if (page.hypothesis().state() != Hypothesis.State.OPEN) continue;
            page.criteria().stream().filter(criterion -> criterion.state() == Criterion.State.MET).forEach(criterion -> each.accept(page, criterion));
        }
    }

    @Override public void close() {
        timer.shutdownNow();
    }
}
