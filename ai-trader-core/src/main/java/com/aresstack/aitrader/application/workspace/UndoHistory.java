package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * What one click took away and can bring back: closed windows and perspectives, values removed from a
 * watchlist, windows put in order all at once. The newest step goes back first.
 *
 * <p>The command bus fills it ({@link WayBack}). Any other place that takes something away from the user
 * may add a step of its own instead of asking "Are you sure?".
 */
public final class UndoHistory {
    /**
     * One step.
     *
     * @param what what happened, a few words without a full stop: "Kurse geschlossen"
     * @param back takes it back; false when that is not possible any more
     * @param key  null, or what makes several deeds one step: a step with the key of the newest takes its place
     */
    public record Step(String what, BooleanSupplier back, Object key) {
        public Step {
            Objects.requireNonNull(what, "what");
            Objects.requireNonNull(back, "back");
        }

        public Step(String what, BooleanSupplier back) {
            this(what, back, null);
        }
    }

    /** @param undone false when the step was just done, true when it was taken back */
    public record Change(Step step, boolean undone) { }

    /** Further back nobody remembers what a step was. */
    private static final int MOST = 30;

    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<Consumer<Change>> observers = new CopyOnWriteArrayList<>();

    public void add(Step step) {
        synchronized (steps) {
            if (step.key() != null && !steps.isEmpty() && step.key() == steps.peek().key()) steps.pop();
            steps.push(step);
            while (steps.size() > MOST) steps.removeLast();
        }
        tell(new Change(step, false));
    }

    /** The step that goes back next. */
    public Optional<Step> newest() {
        synchronized (steps) {
            return Optional.ofNullable(steps.peek());
        }
    }

    /**
     * Takes back the newest step. One that cannot go back any more is dropped, and the one before it is tried.
     *
     * @return the step that was taken back, or empty when there was none
     */
    public Optional<Step> undo() {
        for (;;) {
            Step step;
            synchronized (steps) {
                step = steps.poll();
            }
            if (step == null) return Optional.empty();
            boolean done = step.back().getAsBoolean();
            tell(new Change(step, true));
            if (done) return Optional.of(step);
        }
    }

    /** Told after every step and after every one taken back, on the thread that did it. */
    public Subscription observe(Consumer<Change> observer) {
        observers.add(observer);
        return () -> observers.remove(observer);
    }

    private void tell(Change change) {
        for (Consumer<Change> observer : observers) observer.accept(change);
    }
}
