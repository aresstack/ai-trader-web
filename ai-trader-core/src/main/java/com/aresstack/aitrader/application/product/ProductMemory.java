package com.aresstack.aitrader.application.product;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Executor;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * What the user has set about products and what they were told already, kept between two runs.
 *
 * <p>Thread-safe. Saving happens in the background, so a change on the user interface never waits for the disk.
 */
public final class ProductMemory {
    public interface Store {
        /** What was kept; empty when nothing was, or when it cannot be read. */
        Optional<State> load();

        void save(State state);
    }

    /**
     * @param marks     whether a product is drawn into the chart of its underlying, where the user wants it other than
     *                  usual; by its strongest identifier, apart for the window of the product itself
     * @param reminders when the user wants to hear of a product
     * @param told      occasions that were dealt with, and the last day they were seen
     */
    public record State(Map<String, Boolean> marks, ProductReminders reminders, Map<String, LocalDate> told) {
        /** Longer than any product runs that is still worth a reminder. */
        private static final int KEPT_DAYS = 400;

        public State {
            marks = marks == null ? Map.of() : Map.copyOf(marks);
            reminders = reminders == null ? ProductReminders.USUAL : reminders;
            told = told == null ? Map.of() : Map.copyOf(told);
        }

        /** @param on null for what is usual */
        State marking(String product, Boolean on) {
            Map<String, Boolean> next = new HashMap<>(marks);
            if (on == null) next.remove(product);
            else next.put(product, on);
            return new State(next, reminders, told);
        }

        public State with(ProductReminders others) {
            return new State(marks, others, told);
        }

        State telling(Collection<String> occasions, LocalDate today) {
            Map<String, LocalDate> next = new HashMap<>(told);
            next.values().removeIf(day -> day.isBefore(today.minusDays(KEPT_DAYS)));
            occasions.forEach(occasion -> next.put(occasion, today));
            return new State(marks, reminders, next);
        }

        State forgetting(Predicate<String> occasions) {
            Map<String, LocalDate> next = new HashMap<>(told);
            next.keySet().removeIf(occasions);
            return new State(marks, reminders, next);
        }
    }

    private final Store store;
    private final Executor writer;
    /** One writes at a time. */
    private final Object disk = new Object();
    private State current;

    public ProductMemory(Store store, Executor writer) {
        this.store = Objects.requireNonNull(store, "store");
        this.writer = Objects.requireNonNull(writer, "writer");
        current = store.load().orElseGet(() -> new State(null, null, null));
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

    public void change(UnaryOperator<State> change) {
        synchronized (this) {
            State next = change.apply(current);
            if (next.equals(current)) return;
            current = next;
        }
        writer.execute(this::save);
    }

    /** Takes the latest state only when it is its turn to write, so two quick changes cannot overtake each other. */
    private void save() {
        synchronized (disk) {
            try {
                store.save(current());
            } catch (RuntimeException failure) {
                System.getLogger(ProductMemory.class.getName()).log(System.Logger.Level.WARNING, "Einstellungen zu Scheinen nicht gespeichert", failure);
            }
        }
    }
}
