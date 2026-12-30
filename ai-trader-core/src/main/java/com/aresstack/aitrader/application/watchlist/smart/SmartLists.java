package com.aresstack.aitrader.application.watchlist.smart;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/** All lists that fill themselves, in the order they are offered, and which of them the user does not want to see. */
public final class SmartLists {
    /** Keeps the ids of the hidden lists between two runs of the program. */
    public interface Store {
        Set<String> load();

        void save(Set<String> hidden);

        static Store inMemory() {
            return new Store() {
                @Override public Set<String> load() {
                    return Set.of();
                }

                @Override public void save(Set<String> hidden) {
                }
            };
        }
    }

    private final Store store;
    private final List<SmartList> lists = new CopyOnWriteArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Set<String> hidden;

    public SmartLists(Store store) {
        this.store = store;
        hidden = Set.copyOf(store.load());
    }

    /** Whether an id belongs to such a list, also to one that does not exist any more. */
    public static boolean automatic(String id) {
        return id != null && id.startsWith(SmartList.PREFIX);
    }

    /** Offer a list from now on; a later one with the same id replaces it. */
    public void register(SmartList list) {
        if (!automatic(list.id())) throw new IllegalArgumentException("The id of a list that fills itself begins with " + SmartList.PREFIX);
        lists.removeIf(known -> known.id().equals(list.id()));
        lists.add(list);
        listeners.forEach(Runnable::run);
    }

    public List<SmartList> all() {
        return List.copyOf(lists);
    }

    /** Those the user wants to see. */
    public List<SmartList> visible() {
        return lists.stream().filter(list -> visible(list.id())).toList();
    }

    public Optional<SmartList> find(String id) {
        return lists.stream().filter(list -> list.id().equals(id)).findFirst();
    }

    public boolean visible(String id) {
        return !hidden.contains(id);
    }

    /** Hide a list everywhere, or bring it back. */
    public void show(String id, boolean visible) {
        synchronized (this) {
            Set<String> next = new LinkedHashSet<>(hidden);
            if (visible ? !next.remove(id) : !next.add(id)) return;
            hidden = Set.copyOf(next);
            store.save(hidden);
        }
        listeners.forEach(Runnable::run);
    }

    /** Told, on any thread, when a list was added, hidden or brought back. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
