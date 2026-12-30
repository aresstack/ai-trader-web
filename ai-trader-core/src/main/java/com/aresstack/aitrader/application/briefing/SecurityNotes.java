package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.port.Subscription;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The notes of the user and of his advisors, per security and kept for good. One place for every window: a
 * note written on the page of a share is the same one an advisor reads and the trading diary shows.
 * May be used from any thread; listeners hear of a change on the thread that made it.
 */
public final class SecurityNotes {
    /** Keeps the notes between sessions. */
    public interface Store {
        List<SecurityNote> load();

        void save(List<SecurityNote> notes);

        static Store inMemory() {
            return new Store() {
                @Override public List<SecurityNote> load() {
                    return List.of();
                }

                @Override public void save(List<SecurityNote> notes) {
                }
            };
        }
    }

    private final Store store;
    private final Clock clock;
    private final List<SecurityNote> notes;
    private final List<Consumer<String>> listeners = new CopyOnWriteArrayList<>();

    public SecurityNotes(Store store, Clock clock) {
        this.store = store;
        this.clock = clock;
        this.notes = new ArrayList<>(store.load());
    }

    /** The notes about one security, the newest first. */
    public synchronized List<SecurityNote> of(String key) {
        return notes.stream().filter(note -> note.key().equalsIgnoreCase(key == null ? "" : key.strip()))
                .sorted(Comparator.comparing(SecurityNote::written).reversed()).toList();
    }

    /** Every note, the newest first. */
    public synchronized List<SecurityNote> all() {
        return notes.stream().sorted(Comparator.comparing(SecurityNote::written).reversed()).toList();
    }

    /** @return the note; empty when there is nothing to write down */
    public Optional<SecurityNote> add(String key, String name, String author, String text) {
        if (key == null || key.isBlank() || text == null || text.isBlank()) return Optional.empty();
        SecurityNote note;
        synchronized (this) {
            Instant now = clock.instant();
            note = new SecurityNote(id(now), key.strip().toUpperCase(java.util.Locale.ROOT), name, author, text, now, now);
            notes.add(note);
            store.save(List.copyOf(notes));
        }
        tell(note.key());
        return Optional.of(note);
    }

    /** A new text for a note; an empty one deletes it. */
    public void change(String id, String text) {
        if (text == null || text.isBlank()) {
            delete(id);
            return;
        }
        String key = null;
        synchronized (this) {
            for (int i = 0; i < notes.size(); i++) {
                SecurityNote note = notes.get(i);
                if (!note.id().equals(id) || note.text().equals(text.strip())) continue;
                notes.set(i, new SecurityNote(id, note.key(), note.name(), note.author(), text, note.written(), clock.instant()));
                key = note.key();
            }
            if (key != null) store.save(List.copyOf(notes));
        }
        if (key != null) tell(key);
    }

    public void delete(String id) {
        String key;
        synchronized (this) {
            key = notes.stream().filter(note -> note.id().equals(id)).findFirst().map(SecurityNote::key).orElse(null);
            if (key == null) return;
            notes.removeIf(note -> note.id().equals(id));
            store.save(List.copyOf(notes));
        }
        tell(key);
    }

    /** Puts a deleted note back, for "Rückgängig". */
    public void restore(SecurityNote note) {
        synchronized (this) {
            if (notes.stream().anyMatch(known -> known.id().equals(note.id()))) return;
            notes.add(note);
            store.save(List.copyOf(notes));
        }
        tell(note.key());
    }

    /** @param listener gets the key of the security whose notes changed */
    public Subscription onChange(Consumer<String> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private void tell(String key) {
        listeners.forEach(listener -> listener.accept(key));
    }

    private String id(Instant now) {
        String base = "n" + Long.toString(now.toEpochMilli(), 36);
        String id = base;
        for (int i = 2; ; i++) {
            String wanted = id;
            if (notes.stream().noneMatch(note -> note.id().equals(wanted))) return id;
            id = base + "-" + i;
        }
    }
}
