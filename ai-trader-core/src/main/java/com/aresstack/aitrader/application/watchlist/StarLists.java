package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.Watchlists;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Watchlist;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.stream.Collectors;

/**
 * Which of the user's lists a star speaks of. A standard list the user has named counts alone, whether it is on screen or not.
 * Without one the lists on screen count, and while none is, all of the user's own. Lists that mirror an index never count: they
 * follow their index and would lose the value again.
 *
 * <p>Thread-safe; it holds no lock while it asks for the lists, so it may be asked from inside of them.
 */
public final class StarLists {
    /** Keeps the standard list between two runs of the program. */
    public interface Store {
        /** Its id; empty without one. */
        Optional<String> load();

        void save(Optional<String> id);

        static Store inMemory() {
            return new Store() {
                @Override public Optional<String> load() {
                    return Optional.empty();
                }

                @Override public void save(Optional<String> id) {
                }
            };
        }
    }

    /** How a star is drawn: the value stands on none of the lists that count, on some of them, or on every one. */
    public enum Look {
        EMPTY, PARTLY, FULL
    }

    /**
     * What there is to say about one security.
     *
     * @param counted  the lists its star speaks of
     * @param others   the rest of the user's own lists
     * @param on       the ids of the user's own lists it stands on
     * @param standard whether the user has named the one list that counts
     */
    public record Standing(List<Watchlist> counted, List<Watchlist> others, Set<String> on, boolean standard) {
        public boolean on(Watchlist list) {
            return on.contains(list.id());
        }

        public Look look() {
            long there = counted.stream().filter(this::on).count();
            return there == 0 ? Look.EMPTY : there == counted.size() ? Look.FULL : Look.PARTLY;
        }

        /** The one list a click means; empty when the user has to choose. */
        public Optional<Watchlist> only() {
            return counted.size() == 1 ? Optional.of(counted.getFirst()) : Optional.empty();
        }

        /** What a click does, for a menu or a tooltip. */
        public String action() {
            Watchlist list = only().orElse(null);
            if (list == null) return "Zur Watchlist hinzufügen";
            String name = quoted(list);
            if (on(list)) return standard ? "Aus der Standardliste " + name + " entfernen" : "Aus " + name + " entfernen";
            return standard ? "Zur Standardliste " + name + " hinzufügen" : "Zu " + name + " hinzufügen";
        }

        /** What a click does and where the value stands. */
        public String tip() {
            List<String> lines = new ArrayList<>();
            List<Watchlist> elsewhere = others.stream().filter(this::on).toList();
            if (only().isPresent() || look() == Look.EMPTY) {
                lines.add(action());
                if (!elsewhere.isEmpty()) lines.add((look() == Look.FULL ? "Steht auch auf " : "Steht schon auf ") + names(elsewhere) + ".");
            } else {
                List<Watchlist> missing = counted.stream().filter(list -> !on(list)).toList();
                List<Watchlist> there = counted.stream().filter(this::on).toList();
                lines.add("Steht auf " + names(there) + (missing.isEmpty() ? "." : ", nicht auf " + names(missing) + "."));
                if (!elsewhere.isEmpty()) lines.add("Steht auch auf " + names(elsewhere) + ".");
            }
            if (only().isPresent() && !others.isEmpty()) lines.add("Rechtsklick zeigt alle Listen.");
            return String.join("\n", lines);
        }

        private static String quoted(Watchlist list) {
            return "„" + list.name() + "“";
        }

        /** "„A“, „B“ und „C“"; of many only the first ones by name. */
        private static String names(List<Watchlist> lists) {
            int named = lists.size() > 4 ? 3 : lists.size();
            List<String> parts = new ArrayList<>(lists.subList(0, named).stream().map(Standing::quoted).toList());
            if (named < lists.size()) parts.add(lists.size() - named + " weiteren");
            String last = parts.removeLast();
            return parts.isEmpty() ? last : String.join(", ", parts) + " und " + last;
        }
    }

    private final Watchlists lists;
    private final Store store;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    /** Which list each window on screen shows. */
    private final Map<Object, String> windows = new LinkedHashMap<>();
    private volatile Set<String> open = Set.of();
    private volatile Optional<String> standard;

    public StarLists(Watchlists lists, Store store) {
        this.lists = lists;
        this.store = store;
        standard = store.load();
        lists.observe(all -> changed());
        lists.meant(() -> counted().stream().findFirst());
    }

    /** The lists the user fills by hand. */
    public List<Watchlist> own() {
        return lists.all().stream().filter(list -> list.index().isEmpty()).toList();
    }

    /** The list the user has named for every star; empty without one, also once it is deleted. */
    public Optional<Watchlist> standard() {
        Optional<String> id = standard;
        return id.isEmpty() ? Optional.empty() : own().stream().filter(list -> list.id().equals(id.get())).findFirst();
    }

    /** Name the standard list; it takes the place of the one before. Null for none. */
    public void standard(String id) {
        synchronized (this) {
            Optional<String> next = Optional.ofNullable(id);
            if (next.equals(standard)) return;
            standard = next;
            store.save(next);
        }
        changed();
    }

    /**
     * A window shows this list from now on.
     *
     * @param window tells the windows apart
     * @param id     null when it shows none, is out of sight or was closed
     */
    public void shown(Object window, String id) {
        synchronized (this) {
            if (id == null) windows.remove(window);
            else windows.put(window, id);
            Set<String> next = new LinkedHashSet<>(windows.values());
            if (next.equals(open)) return;
            open = next;
        }
        changed();
    }

    /** The lists that count at the moment, in the order the user has given them. */
    public List<Watchlist> counted() {
        return standard().map(List::of).orElseGet(() -> onScreen(own()));
    }

    private List<Watchlist> onScreen(List<Watchlist> own) {
        Set<String> seen = open;
        List<Watchlist> shown = own.stream().filter(list -> seen.contains(list.id())).toList();
        return shown.isEmpty() ? own : shown;
    }

    /** What the star of a security says. */
    public Standing of(String instrumentId, String isin) {
        List<Watchlist> own = own();
        Optional<Watchlist> named = standard();
        List<Watchlist> counted = named.map(List::of).orElseGet(() -> onScreen(own));
        Set<String> on = own.stream().filter(list -> !list.entriesOf(instrumentId, isin).isEmpty()).map(Watchlist::id).collect(Collectors.toSet());
        return new Standing(counted, own.stream().filter(list -> !counted.contains(list)).toList(), on, named.isPresent());
    }

    /** Told, on any thread, when a star may look different: a list has changed, another one is on screen, another one is standard. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void changed() {
        listeners.forEach(Runnable::run);
    }
}
