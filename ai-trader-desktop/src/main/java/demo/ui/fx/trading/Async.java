package demo.ui.fx.trading;

import javafx.application.Platform;

import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Runs blocking work of one view off the JavaFX thread and delivers only the newest result:
 * every start outdates the runs before it, so a late answer for an earlier instrument, account
 * or input never reaches the screen.
 */
final class Async {
    private final Executor worker;
    private long generation;
    private boolean closed;

    Async(Executor worker) {
        this.worker = worker == null ? Runnable::run : worker;
    }

    /** Outdate everything that is still running. */
    void invalidate() {
        generation++;
    }

    <T> void run(Supplier<T> work, Consumer<T> done, Consumer<Throwable> failed) {
        long mine = ++generation;
        worker.execute(() -> {
            T result;
            try {
                result = work.get();
            } catch (RuntimeException failure) {
                onFx(() -> {
                    if (mine == generation && !closed) failed.accept(failure);
                });
                return;
            }
            onFx(() -> {
                if (mine == generation && !closed) done.accept(result);
            });
        });
    }

    void close() {
        closed = true;
        generation++;
    }

    static void onFx(Runnable action) {
        if (Platform.isFxApplicationThread()) action.run();
        else Platform.runLater(action);
    }
}
