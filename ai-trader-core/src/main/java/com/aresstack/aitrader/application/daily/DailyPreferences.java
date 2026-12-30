package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;

/** The settings of the reports in effect: read once, written at every change, told to whoever listens. */
public final class DailyPreferences {
    /** Where the settings are kept between two runs of the program. */
    public interface Store {
        Optional<DailySettings> load();

        void save(DailySettings settings);

        static Store none() {
            return new Store() {
                @Override public Optional<DailySettings> load() {
                    return Optional.empty();
                }

                @Override public void save(DailySettings settings) {
                }
            };
        }
    }

    private final Store store;
    private final List<Consumer<DailySettings>> listeners = new CopyOnWriteArrayList<>();
    private volatile DailySettings current;

    public DailyPreferences(Store store) {
        this.store = store;
        current = store.load().orElseGet(DailySettings::standard);
    }

    public DailySettings current() {
        return current;
    }

    public void change(UnaryOperator<DailySettings> change) {
        DailySettings changed;
        synchronized (this) {
            changed = change.apply(current);
            if (changed.equals(current)) return;
            current = changed;
            store.save(changed);
        }
        listeners.forEach(listener -> listener.accept(changed));
    }

    public Subscription onChange(Consumer<DailySettings> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
