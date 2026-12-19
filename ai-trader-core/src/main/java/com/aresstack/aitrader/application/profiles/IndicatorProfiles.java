package com.aresstack.aitrader.application.profiles;

import com.aresstack.aitrader.application.port.IndicatorProfileStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Shared, thread-safe access to the reusable indicator profiles for every chart.
 *
 * <p>Changes are persisted synchronously; observers receive the complete new set so every open
 * indicator popup shows the same profiles.
 */
public final class IndicatorProfiles {
    private final IndicatorProfileStore store;
    private final List<Consumer<IndicatorProfileSet>> observers = new CopyOnWriteArrayList<>();
    private IndicatorProfileSet current;

    public IndicatorProfiles(IndicatorProfileStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    public synchronized IndicatorProfileSet snapshot() {
        if (current == null) current = store.load();
        return current;
    }

    public List<IndicatorProfile> all() {
        return snapshot().profiles();
    }

    public Optional<IndicatorProfile> find(String id) {
        return snapshot().find(id);
    }

    /** Profile applied to newly opened charts, if one is chosen and still exists. */
    public Optional<IndicatorProfile> defaultProfile() {
        return snapshot().defaultProfile();
    }

    public Subscription observe(Consumer<IndicatorProfileSet> observer) {
        observers.add(observer);
        return () -> observers.remove(observer);
    }

    public synchronized IndicatorProfile create(String name, List<OverlaySpec> indicators) {
        IndicatorProfile created = new IndicatorProfile(UUID.randomUUID().toString(), uniqueName(name, null), indicators);
        List<IndicatorProfile> updated = new ArrayList<>(all());
        updated.add(created);
        commit(new IndicatorProfileSet(updated, snapshot().defaultId()));
        return created;
    }

    /** Copy directly after the original, named "… (Kopie)" and made unique. */
    public synchronized IndicatorProfile duplicate(String id) {
        IndicatorProfile original = require(id);
        IndicatorProfile copy = new IndicatorProfile(UUID.randomUUID().toString(),
                uniqueName(original.name() + " (Kopie)", null), original.indicators());
        List<IndicatorProfile> updated = new ArrayList<>(all());
        updated.add(updated.indexOf(original) + 1, copy);
        commit(new IndicatorProfileSet(updated, snapshot().defaultId()));
        return copy;
    }

    public synchronized IndicatorProfile rename(String id, String name) {
        IndicatorProfile renamed = require(id).withName(uniqueName(name, id));
        return replace(renamed);
    }

    /** Overwrite the profile's indicators, e.g. with the current chart's list. */
    public synchronized IndicatorProfile update(String id, List<OverlaySpec> indicators) {
        return replace(require(id).withIndicators(indicators));
    }

    public synchronized void delete(String id) {
        List<IndicatorProfile> updated = new ArrayList<>(all());
        if (!updated.removeIf(profile -> profile.id().equals(id))) return;
        commit(new IndicatorProfileSet(updated, snapshot().defaultId()));
    }

    /** Choose the default profile for new charts; {@code null} clears it. */
    public synchronized void setDefault(String id) {
        if (id != null) require(id);
        if (Objects.equals(id, snapshot().defaultId())) return;
        commit(new IndicatorProfileSet(all(), id));
    }

    private IndicatorProfile replace(IndicatorProfile changed) {
        List<IndicatorProfile> updated = new ArrayList<>(all());
        for (int i = 0; i < updated.size(); i++) if (updated.get(i).id().equals(changed.id())) updated.set(i, changed);
        commit(new IndicatorProfileSet(updated, snapshot().defaultId()));
        return changed;
    }

    private IndicatorProfile require(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("Indikatorprofil nicht gefunden."));
    }

    /** Names are unique ignoring case; a clash gets a running number such as "Trend 2". */
    private String uniqueName(String requested, String ownId) {
        String base = IndicatorProfile.normaliseName(requested);
        String candidate = base;
        for (int number = 2; taken(candidate, ownId); number++) candidate = base + " " + number;
        return candidate;
    }

    private boolean taken(String name, String ownId) {
        return all().stream().anyMatch(profile -> !profile.id().equals(ownId) && profile.name().equalsIgnoreCase(name));
    }

    private void commit(IndicatorProfileSet updated) {
        store.save(updated);
        current = updated;
        for (Consumer<IndicatorProfileSet> observer : observers) observer.accept(updated);
    }
}
