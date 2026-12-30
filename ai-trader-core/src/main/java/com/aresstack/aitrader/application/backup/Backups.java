package com.aresstack.aitrader.application.backup;

import com.aresstack.aitrader.application.port.Subscription;

import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

/**
 * The safety net under the user's own data: one state a day, the last ten kept, each of them can be brought back
 * as a whole or in parts, here or on another computer. KeePass and access keys are never part of it.
 *
 * <p>Except for {@link #onChange} and {@link #describe} every call may take a while and belongs on a background
 * thread; two of them never run at the same time.
 */
public final class Backups {
    /** So many states are kept; a new one pushes out an old one. */
    public static final int KEPT = 10;

    private final BackupStore store;
    private final Clock clock;
    private final ZoneId zone;
    private final Map<BackupPart, Supplier<String>> summaries = Collections.synchronizedMap(new EnumMap<>(BackupPart.class));
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    public Backups(BackupStore store, Clock clock, ZoneId zone) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    /** Lets a feature say how much there is of its data, in the user's words, e.g. "3 Listen, 27 Werte". */
    public void describe(BackupPart part, Supplier<String> summary) {
        summaries.put(part, summary);
    }

    /** Called, on a background thread, whenever the kept states or the settings have changed. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    public synchronized BackupSettings settings() {
        return store.settings();
    }

    public void change(BackupSettings settings) {
        synchronized (this) {
            if (settings.equals(store.settings())) return;
            store.save(settings);
        }
        tell();
    }

    /**
     * Keeps the states in another folder from now on. Those kept so far are copied there, so that the new folder
     * is complete by itself; the old files stay where they are.
     */
    public void moveTo(Path folder) {
        synchronized (this) {
            BackupSettings before = store.settings();
            if (before.folder().equals(folder)) return;
            List<BackupState> kept;
            try {
                kept = own();
            } catch (BackupException unreachable) {
                // Often the very reason for choosing another folder.
                kept = List.of();
            }
            for (BackupState state : kept) store.copy(state, folder.resolve(state.file().getFileName().toString()));
            store.save(before.withFolder(folder));
        }
        tell();
    }

    /** The kept states, the newest first. */
    public synchronized List<BackupState> states() {
        return store.states();
    }

    /** Makes a state now. */
    public BackupState save(BackupState.Reason reason) {
        BackupState made;
        synchronized (this) {
            made = store.write(reason, clock.instant(), summaries());
            for (BackupState old : surplus(own(), KEPT, zone)) {
                if (!old.file().equals(made.file())) store.delete(old);
            }
        }
        tell();
        return made;
    }

    /** Makes the state of the day when it is wanted and there is none yet. */
    public Optional<BackupState> daily() {
        synchronized (this) {
            if (!store.settings().daily()) return Optional.empty();
            LocalDate today = LocalDate.ofInstant(clock.instant(), zone);
            boolean there = own().stream()
                    // A state from before a restore is not how things are now.
                    .anyMatch(state -> state.reason() != BackupState.Reason.BEFORE_RESTORE && day(state, zone).equals(today));
            if (there) return Optional.empty();
        }
        return Optional.of(save(BackupState.Reason.DAILY));
    }

    /** Makes a state of now in a file of the user's choice, for another computer. */
    public BackupState export(Path target) {
        BackupState made = save(BackupState.Reason.ASKED);
        synchronized (this) {
            store.copy(made, target);
        }
        return made;
    }

    /** What is in a file, wherever it lies. */
    public synchronized BackupState read(Path file) {
        return store.read(file);
    }

    /** What there is right now, by kind, to compare a state with. */
    public synchronized Map<BackupPart, PartContent> present() {
        Map<BackupPart, PartContent> now = new EnumMap<>(BackupPart.class);
        now.putAll(store.present());
        Map<BackupPart, String> words = summaries();
        now.replaceAll((part, content) -> content.withSummary(words.getOrDefault(part, "")));
        return now;
    }

    /** Has these parts of a state brought back at the next start of the program. */
    public synchronized void restoreAtNextStart(BackupState state, Set<BackupPart> parts) {
        if (parts.isEmpty()) throw new BackupException("Es ist nichts zum Zurückholen ausgewählt.");
        store.prepareRestore(state, parts);
    }

    /** What the start of this run brought back. */
    public synchronized Optional<RestoreResult> restored() {
        return store.restored();
    }

    private List<BackupState> own() {
        return store.states().stream().filter(BackupState::own).toList();
    }

    private Map<BackupPart, String> summaries() {
        Map<BackupPart, String> words = new EnumMap<>(BackupPart.class);
        Map<BackupPart, Supplier<String>> asked = new EnumMap<>(BackupPart.class);
        synchronized (summaries) {
            asked.putAll(summaries);
        }
        asked.forEach((part, supplier) -> {
            try {
                String text = supplier.get();
                if (text != null && !text.isBlank()) words.put(part, text.strip());
            } catch (RuntimeException unknown) {
                // A state without its description is better than none.
                System.getLogger(Backups.class.getName()).log(System.Logger.Level.WARNING, "Umfang von " + part + " unbekannt", unknown);
            }
        });
        return words;
    }

    private void tell() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                System.getLogger(Backups.class.getName()).log(System.Logger.Level.WARNING, "Änderung der Sicherungen nicht angezeigt", failure);
            }
        }
    }

    private static LocalDate day(BackupState state, ZoneId zone) {
        return LocalDate.ofInstant(state.created(), zone);
    }

    /**
     * The states that go when only so many may stay. Where a day has several, its older ones go first, so that a
     * few states made by hand on one day do not push out the whole week before; after that the oldest go.
     *
     * @param newestFirst all states, the newest first
     */
    static List<BackupState> surplus(List<BackupState> newestFirst, int keep, ZoneId zone) {
        List<BackupState> left = new ArrayList<>(newestFirst);
        List<BackupState> gone = new ArrayList<>();
        while (left.size() > keep) {
            int leaving = left.size() - 1;
            for (int i = left.size() - 1; i > 0; i--) {
                if (day(left.get(i), zone).equals(day(left.get(i - 1), zone))) {
                    leaving = i;
                    break;
                }
            }
            gone.add(left.remove(leaving));
        }
        return gone;
    }
}
