package demo.ui.fx.panel;

import com.aresstack.aitrader.application.port.Subscription;
import javafx.application.Platform;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * What a window about one venue listens to. Subscriptions are opened away from the screen and end together when the window turns
 * to another venue; what is still on its way from there then belongs to nobody. However often prices come, the window gets the
 * newest once per picture. Everything here is called on the screen's thread.
 */
final class LiveFeeds implements AutoCloseable {
    /** Opens a stream; it hands over each new state and, when it breaks, why. */
    @FunctionalInterface
    interface Source<T> {
        Subscription open(Consumer<T> value, Consumer<Throwable> failure);
    }

    private final Executor worker;
    private final Consumer<Throwable> failed;
    private final List<Subscription> running = new ArrayList<>();
    private long version;
    private boolean closed;

    /** @param failed told when a stream cannot be opened or breaks */
    LiveFeeds(Executor worker, Consumer<Throwable> failed) {
        this.worker = worker;
        this.failed = failed;
    }

    /** Everything followed until now ends. */
    void end() {
        version++;
        List<Subscription> before = List.copyOf(running);
        running.clear();
        if (!before.isEmpty()) worker.execute(() -> before.forEach(Subscription::close));
    }

    <T> void follow(Source<T> source, Consumer<T> newest) {
        long mine = version;
        AtomicReference<T> latest = new AtomicReference<>();
        worker.execute(() -> {
            try {
                Subscription created = source.open(value -> {
                    // Several changes within one pulse are one picture.
                    if (latest.getAndSet(value) == null) onScreen(mine, () -> newest.accept(latest.getAndSet(null)));
                }, failure -> onScreen(mine, () -> failed.accept(failure)));
                Platform.runLater(() -> {
                    if (closed || version != mine) worker.execute(created::close);
                    else running.add(created);
                });
            } catch (RuntimeException failure) {
                onScreen(mine, () -> failed.accept(failure));
            }
        });
    }

    private void onScreen(long mine, Runnable action) {
        Platform.runLater(() -> {
            if (!closed && version == mine) action.run();
        });
    }

    @Override public void close() {
        closed = true;
        end();
    }
}
