package demo.ui.fx.research.school.replay;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.replay.ReplayDesk;
import com.aresstack.aitrader.domain.replay.ReplayExercise;
import com.aresstack.aitrader.domain.replay.ReplaySnapshot;
import demo.ui.fx.research.school.SchoolReplay;
import demo.ui.fx.workspace.DesktopContext;
import demo.ui.fx.workspace.FxWorkspace;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.function.Consumer;

/** The exercises as the school shows them. Every view of them looks at the one desk, and at the chart the way the user likes it. */
final class ReplayExercises implements SchoolReplay {
    /** Volume is what most cases are decided by, so it is there from the start. */
    static final ReplayFiles.Look FIRST = new ReplayFiles.Look(List.of(IndicatorSpec.of(IndicatorType.VOLUME)), false);
    private static final int ALBUM = 60;

    private final ReplayDesk desk;
    private final ReplayFiles files;
    private final Executor worker;
    private final Runnable opened;
    private final List<Consumer<ReplayFiles.Look>> watching = new ArrayList<>();
    /** The cases played last, to look at again. */
    private final Map<String, ReplaySnapshot> album = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, ReplaySnapshot> eldest) {
            return size() > ALBUM;
        }
    };
    /** Null until it is read. */
    private ReplayFiles.Look look;
    private boolean reading;

    /** @param opened called when the exercises are opened */
    ReplayExercises(ReplayDesk desk, ReplayFiles files, Executor worker, Runnable opened) {
        this.desk = desk;
        this.files = files;
        this.worker = worker;
        this.opened = opened;
    }

    @Override public List<Exercise> exercises() {
        return Arrays.stream(ReplayExercise.values()).map(exercise -> new Exercise(exercise.id(), exercise.title(), exercise.summary())).toList();
    }

    @Override public void choose(String exerciseId) {
        desk.open(ReplayExercise.of(exerciseId).orElse(null));
    }

    @Override public View open(String exerciseId, int cases, DesktopContext context, FxWorkspace workspace, Runnable finished) {
        opened.run();
        read();
        return new ReplayView(desk, this, ReplayExercise.of(exerciseId).orElse(null), cases, context, finished);
    }

    /** Finished cases by {@link com.aresstack.aitrader.domain.replay.ReplayRecord#key()}. */
    Map<String, ReplaySnapshot> album() {
        return album;
    }

    private void read() {
        if (look != null || reading) return;
        reading = true;
        worker.execute(() -> {
            ReplayFiles.Look found = files.look().orElse(FIRST);
            Platform.runLater(() -> {
                reading = false;
                if (look == null) look(found, false);
            });
        });
    }

    /** How the user likes the chart; before that is read, somebody who knows the exercises and has changed nothing. */
    ReplayFiles.Look look() {
        return look != null ? look : FIRST.welcomedNow();
    }

    void look(ReplayFiles.Look chosen) {
        look(chosen, true);
    }

    private void look(ReplayFiles.Look chosen, boolean keep) {
        if (chosen.equals(look)) return;
        look = chosen;
        if (keep) worker.execute(() -> files.save(chosen));
        for (Consumer<ReplayFiles.Look> each : List.copyOf(watching)) each.accept(chosen);
    }

    /** Hears of every change until the returned action runs. */
    Runnable watch(Consumer<ReplayFiles.Look> listener) {
        watching.add(listener);
        return () -> watching.remove(listener);
    }
}
