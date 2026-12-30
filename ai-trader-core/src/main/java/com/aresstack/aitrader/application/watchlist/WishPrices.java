package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The prices a user waits for, at most one for each security and kept for good. May be used from any thread; listeners hear of
 * a change on the thread that made it.
 */
public final class WishPrices {
    /** Keeps the wishes between sessions. */
    public interface Store {
        List<WishPrice> load();

        void save(List<WishPrice> wishes);

        static Store inMemory() {
            return new Store() {
                @Override public List<WishPrice> load() {
                    return List.of();
                }

                @Override public void save(List<WishPrice> wishes) {
                }
            };
        }
    }

    private final Store store;
    private final Map<String, WishPrice> wishes = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public WishPrices(Store store) {
        this.store = store;
        store.load().forEach(wish -> wishes.put(wish.key(), wish));
    }

    /** @param key the security, see {@link Watched#key()} */
    public synchronized Optional<WishPrice> of(String key) {
        return Optional.ofNullable(wishes.get(key));
    }

    /** Takes the place of the one the security had. */
    public void set(WishPrice wish) {
        synchronized (this) {
            if (wish.equals(wishes.put(wish.key(), wish))) return;
            store.save(List.copyOf(wishes.values()));
        }
        listeners.forEach(Runnable::run);
    }

    public void remove(String key) {
        synchronized (this) {
            if (wishes.remove(key) == null) return;
            store.save(List.copyOf(wishes.values()));
        }
        listeners.forEach(Runnable::run);
    }

    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
