package demo.ui.fx.research.pullback;

import com.aresstack.aitrader.application.port.Subscription;
import javafx.application.Platform;

import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * Brings what a background source tells to the JavaFX thread: always the newest, however fast it comes, and nothing
 * any more once the window has turned to something else.
 */
final class Latest<T> implements AutoCloseable {
    private final AtomicReference<T> waiting = new AtomicReference<>();
    private final Consumer<T> show;
    private Subscription source = () -> { };
    private boolean closed;

    private Latest(Consumer<T> show) {
        this.show = show;
    }

    /** Listens to a source until closed. On the JavaFX thread, like everything here but the source itself. */
    static <T> Latest<T> of(Consumer<T> show, Function<Consumer<T>, Subscription> source) {
        Latest<T> latest = new Latest<>(show);
        latest.source = source.apply(latest::hear);
        return latest;
    }

    private void hear(T value) {
        if (waiting.getAndSet(value) == null) Platform.runLater(this::take);
    }

    private void take() {
        T value = waiting.getAndSet(null);
        if (value != null && !closed) show.accept(value);
    }

    @Override public void close() {
        if (closed) return;
        closed = true;
        source.close();
    }
}
