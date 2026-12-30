package com.aresstack.aitrader.application.trader;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/**
 * The one place that knows what the user trades. Windows read {@link #current()} and follow
 * {@link #onChange}; whoever lets the user set something calls {@link #change}, and it applies everywhere.
 *
 * <p>Thread-safe. Listeners are called on the changing thread and must hand over quickly.
 */
public final class TraderProfiles {
    /** Where the profile is kept between two runs. */
    public interface Store {
        /** The kept profile; empty when nothing was kept or it cannot be read. */
        Optional<TraderProfile> load();

        void save(TraderProfile profile);
    }

    private final Store store;
    private final Executor writer;
    private final List<Consumer<TraderProfile>> listeners = new CopyOnWriteArrayList<>();
    private TraderProfile current;
    private boolean chosen;

    /** @param writer runs the saving, so that a change on the user interface never waits for the disk */
    public TraderProfiles(Store store, Executor writer) {
        this.store = Objects.requireNonNull(store, "store");
        this.writer = Objects.requireNonNull(writer, "writer");
        Optional<TraderProfile> kept = store.load();
        chosen = kept.isPresent();
        current = kept.orElseGet(TraderProfile::standard);
    }

    public synchronized TraderProfile current() {
        return current;
    }

    /** Whether the user has ever set anything; until then the defaults apply. */
    public synchronized boolean chosen() {
        return chosen;
    }

    /** Applies a change, tells everyone and keeps it. A change that alters nothing only counts as confirmed. */
    public TraderProfile change(UnaryOperator<TraderProfile> change) {
        TraderProfile after;
        boolean altered;
        synchronized (this) {
            after = Objects.requireNonNull(change.apply(current), "profile");
            altered = !after.equals(current);
            if (!altered && chosen) return current;
            current = after;
            chosen = true;
            writer.execute(this::save);
        }
        if (altered) tell(after);
        return after;
    }

    /** Called with the new profile after every change, until closed. */
    public Subscription onChange(Consumer<TraderProfile> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Always writes the latest state, so two quick changes cannot overtake each other. */
    private void save() {
        TraderProfile latest = current();
        try {
            store.save(latest);
        } catch (RuntimeException failure) {
            System.getLogger(TraderProfiles.class.getName()).log(System.Logger.Level.WARNING, "„Mein Handel“ nicht gespeichert", failure);
        }
    }

    private void tell(TraderProfile profile) {
        for (Consumer<TraderProfile> listener : listeners) {
            try {
                listener.accept(profile);
            } catch (RuntimeException failure) {
                // One window that stumbles over the change must not keep it from the others.
                System.getLogger(TraderProfiles.class.getName()).log(System.Logger.Level.WARNING, "„Mein Handel“ nicht übernommen", failure);
            }
        }
    }
}
