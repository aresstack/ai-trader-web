package com.aresstack.aitrader.application.product;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;

/**
 * What the user has set about products, kept between two runs.
 *
 * <p>Thread-safe. Saving happens in the background, so a change on the user interface never waits for the disk.
 */
public final class ProductMemory {
    public interface Store {
        /** What was kept; empty when nothing was, or when it cannot be read. */
        Optional<State> load();

        void save(State state);
    }

    /** @param marks whether a product is drawn into the chart of its underlying, where the user decided it by hand; by its strongest identifier */
    public record State(Map<String, Boolean> marks) {
        public State {
            marks = marks == null ? Map.of() : Map.copyOf(marks);
        }

        State marking(String product, boolean on) {
            Map<String, Boolean> next = new HashMap<>(marks);
            next.put(product, on);
            return new State(next);
        }
    }

    private final Store store;
    private final Executor writer;
    private State current;

    public ProductMemory(Store store, Executor writer) {
        this.store = Objects.requireNonNull(store, "store");
        this.writer = Objects.requireNonNull(writer, "writer");
        current = store.load().orElseGet(() -> new State(null));
    }

    /** Forgets everything with the program. */
    public static ProductMemory forgetful() {
        return new ProductMemory(new Store() {
            @Override public Optional<State> load() { return Optional.empty(); }
            @Override public void save(State state) { }
        }, Runnable::run);
    }

    public synchronized State current() {
        return current;
    }

    public synchronized void change(UnaryOperator<State> change) {
        State next = change.apply(current);
        if (next.equals(current)) return;
        current = next;
        writer.execute(this::save);
    }

    /** Always writes the latest state, so two quick changes cannot overtake each other. */
    private void save() {
        try {
            store.save(current());
        } catch (RuntimeException failure) {
            System.getLogger(ProductMemory.class.getName()).log(System.Logger.Level.WARNING, "Einstellungen zu Scheinen nicht gespeichert", failure);
        }
    }
}
