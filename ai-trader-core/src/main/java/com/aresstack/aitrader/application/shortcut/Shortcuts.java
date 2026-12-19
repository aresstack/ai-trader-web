package com.aresstack.aitrader.application.shortcut;

import com.aresstack.aitrader.application.port.ShortcutStore;
import com.aresstack.aitrader.application.port.Subscription;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Current key bindings of the named desk commands: defaults from the catalog, overridden by the
 * user's stored choices. Changes are validated as a whole, persisted as overrides only and
 * announced to listeners so the UI can rebind at once.
 */
public final class Shortcuts {
    /** Several actions sharing one combination. */
    public record Conflict(KeyChord chord, List<String> actionIds) { }

    private final Map<String, ShortcutAction> actions = new LinkedHashMap<>();
    private final ShortcutStore store;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Map<String, KeyChord> bindings;

    public Shortcuts(List<ShortcutAction> catalog, ShortcutStore store) {
        for (ShortcutAction action : catalog) {
            if (actions.putIfAbsent(action.id(), action) != null) {
                throw new IllegalArgumentException("Doppelte Aktion: " + action.id());
            }
        }
        this.store = Objects.requireNonNull(store, "store");
        bindings = resolve(loadOverrides());
    }

    public List<ShortcutAction> actions() {
        return List.copyOf(actions.values());
    }

    public Optional<ShortcutAction> action(String id) {
        return Optional.ofNullable(actions.get(id));
    }

    public Optional<KeyChord> binding(String id) {
        return Optional.ofNullable(bindings.get(id));
    }

    /** Bound actions only, in catalog order. */
    public Map<String, KeyChord> bindings() {
        return bindings;
    }

    /** Factory bindings, in catalog order. */
    public Map<String, KeyChord> defaults() {
        Map<String, KeyChord> result = new LinkedHashMap<>();
        actions.values().forEach(action -> {
            if (action.defaultBinding() != null) result.put(action.id(), action.defaultBinding());
        });
        return Collections.unmodifiableMap(result);
    }

    /** Combinations used by more than one action. */
    public static List<Conflict> conflicts(Map<String, KeyChord> proposed) {
        Map<KeyChord, List<String>> byChord = new LinkedHashMap<>();
        proposed.forEach((id, chord) -> {
            if (chord != null) byChord.computeIfAbsent(chord, ignored -> new ArrayList<>()).add(id);
        });
        List<Conflict> result = new ArrayList<>();
        byChord.forEach((chord, ids) -> {
            if (ids.size() > 1) result.add(new Conflict(chord, List.copyOf(ids)));
        });
        return result;
    }

    /** Everything that prevents saving the proposed assignment, as readable sentences. */
    public List<String> problems(Map<String, KeyChord> proposed) {
        List<String> result = new ArrayList<>();
        proposed.forEach((id, chord) -> {
            if (!actions.containsKey(id)) result.add("Unbekannte Aktion: " + id);
            else if (chord != null) chord.problem().ifPresent(reason ->
                    result.add(chord.display() + " für „" + label(id) + "“ " + reason + "."));
        });
        for (Conflict conflict : conflicts(proposed)) {
            result.add(conflict.chord().display() + " ist mehrfach belegt: "
                    + String.join(", ", conflict.actionIds().stream().map(id -> "„" + label(id) + "“").toList()) + ".");
        }
        return result;
    }

    /**
     * Replace all bindings. Actions missing from the map are unbound.
     *
     * @throws IllegalArgumentException listing every problem; nothing is changed then
     */
    public synchronized void apply(Map<String, KeyChord> proposed) {
        Map<String, KeyChord> cleaned = new LinkedHashMap<>();
        proposed.forEach((id, chord) -> {
            if (chord != null) cleaned.put(id, chord);
        });
        List<String> problems = problems(cleaned);
        if (!problems.isEmpty()) throw new IllegalArgumentException(String.join("\n", problems));
        Map<String, String> overrides = new LinkedHashMap<>();
        for (ShortcutAction action : actions.values()) {
            KeyChord chosen = cleaned.get(action.id());
            if (!Objects.equals(chosen, action.defaultBinding())) {
                overrides.put(action.id(), chosen == null ? "" : chosen.text());
            }
        }
        store.save(overrides);
        bindings = resolve(overrides);
        listeners.forEach(Runnable::run);
    }

    public void resetAll() {
        apply(defaults());
    }

    /** Called after every successful change. */
    public Subscription observe(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private String label(String id) {
        ShortcutAction action = actions.get(id);
        return action == null ? id : action.label();
    }

    private Map<String, String> loadOverrides() {
        try {
            return store.load();
        } catch (RuntimeException unreadable) {
            return Map.of();
        }
    }

    /**
     * Defaults plus overrides. Unknown ids and unparsable or unsafe entries are ignored; if the
     * stored file still holds a conflict, the action listed first in the catalog keeps the chord.
     */
    private Map<String, KeyChord> resolve(Map<String, String> overrides) {
        Map<String, KeyChord> result = new LinkedHashMap<>();
        Map<KeyChord, String> taken = new LinkedHashMap<>();
        for (ShortcutAction action : actions.values()) {
            KeyChord chord = action.defaultBinding();
            String stored = overrides.get(action.id());
            if (stored != null) {
                chord = stored.isBlank() ? null : KeyChord.tryParse(stored)
                        .filter(parsed -> parsed.problem().isEmpty()).orElse(action.defaultBinding());
            }
            if (chord != null && taken.putIfAbsent(chord, action.id()) == null) result.put(action.id(), chord);
        }
        return Collections.unmodifiableMap(result);
    }
}
