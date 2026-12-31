package com.aresstack.aitrader.application.chart.template;

import com.aresstack.aitrader.application.port.ChartTemplateStore;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.domain.Instrument;

import java.util.ArrayList;
import java.util.Collection;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * The chart templates, shared by every chart and safe from any thread. A change is written at once; observers get the whole
 * new set, so that all open charts offer the same templates.
 */
public final class ChartTemplates {
    private final ChartTemplateStore store;
    private final List<Consumer<ChartTemplateSet>> observers = new CopyOnWriteArrayList<>();
    private ChartTemplateSet current;

    public ChartTemplates(ChartTemplateStore store) {
        this.store = Objects.requireNonNull(store, "store");
    }

    public synchronized ChartTemplateSet snapshot() {
        if (current == null) current = store.load();
        return current;
    }

    /** The user's own; {@link ChartTemplate#STANDARD} stands before them wherever they are listed. */
    public List<ChartTemplate> all() {
        return snapshot().templates();
    }

    public Optional<ChartTemplate> find(String id) {
        return snapshot().find(id);
    }

    /** What a new chart looks like. */
    public ChartTemplate startOf(ChartedKind kind) {
        return snapshot().chosen(kind).orElse(ChartTemplate.STANDARD);
    }

    /**
     * A new chart with the template the user has chosen for its kind; without one it stays as it is.
     *
     * @param instrument null while nobody knows what the chart will show: most show a share
     */
    public ChartSettings fresh(Instrument instrument, ChartSettings chart) {
        return snapshot().chosen(instrument == null ? ChartedKind.SHARE : ChartedKind.of(instrument))
                .map(template -> template.applyTo(chart)).orElse(chart);
    }

    public Subscription observe(Consumer<ChartTemplateSet> observer) {
        observers.add(observer);
        return () -> observers.remove(observer);
    }

    public synchronized ChartTemplate create(String name, Collection<ChartTemplate.Part> parts, ChartSettings settings) {
        ChartTemplate created = new ChartTemplate(UUID.randomUUID().toString(), uniqueName(name, null), ChartTemplate.partsOf(parts), settings);
        List<ChartTemplate> updated = new ArrayList<>(all());
        updated.add(created);
        commit(updated, snapshot().defaults());
        return created;
    }

    /** A copy right after the original, named "… (Kopie)". */
    public synchronized ChartTemplate duplicate(String id) {
        ChartTemplate original = require(id);
        ChartTemplate copy = new ChartTemplate(UUID.randomUUID().toString(), uniqueName(original.name() + " (Kopie)", null), original.parts(), original.settings());
        List<ChartTemplate> updated = new ArrayList<>(all());
        updated.add(updated.indexOf(original) + 1, copy);
        commit(updated, snapshot().defaults());
        return copy;
    }

    public synchronized ChartTemplate rename(String id, String name) {
        return replace(require(id).withName(uniqueName(name, id)));
    }

    /** From now on the template shows what a chart shows now; it keeps the parts it holds. */
    public synchronized ChartTemplate update(String id, ChartSettings settings) {
        return replace(require(id).withSettings(settings));
    }

    public synchronized void delete(String id) {
        List<ChartTemplate> updated = new ArrayList<>(all());
        if (updated.removeIf(template -> template.id().equals(id))) commit(updated, snapshot().defaults());
    }

    /** What new charts of a kind start with; {@code null} or the standard's id for the standard. */
    public synchronized void setStart(ChartedKind kind, String id) {
        boolean standard = id == null || id.equals(ChartTemplate.STANDARD.id());
        if (!standard) require(id);
        Map<ChartedKind, String> updated = new EnumMap<>(ChartedKind.class);
        updated.putAll(snapshot().defaults());
        if (standard) updated.remove(kind);
        else updated.put(kind, id);
        if (!updated.equals(snapshot().defaults())) commit(all(), updated);
    }

    private ChartTemplate replace(ChartTemplate changed) {
        commit(all().stream().map(template -> template.id().equals(changed.id()) ? changed : template).toList(), snapshot().defaults());
        return changed;
    }

    private ChartTemplate require(String id) {
        return find(id).orElseThrow(() -> new IllegalArgumentException("Diese Vorlage gibt es nicht mehr."));
    }

    /** Unique ignoring case, also against the standard; a clash gets a running number such as "Trend 2". */
    private String uniqueName(String requested, String ownId) {
        String base = ChartTemplate.nameOf(requested), candidate = base;
        for (int number = 2; taken(candidate, ownId); number++) candidate = base + " " + number;
        return candidate;
    }

    private boolean taken(String name, String ownId) {
        return name.equalsIgnoreCase(ChartTemplate.STANDARD.name())
                || all().stream().anyMatch(template -> !template.id().equals(ownId) && template.name().equalsIgnoreCase(name));
    }

    private void commit(List<ChartTemplate> templates, Map<ChartedKind, String> defaults) {
        ChartTemplateSet updated = new ChartTemplateSet(templates, defaults);
        store.save(updated);
        current = updated;
        for (Consumer<ChartTemplateSet> observer : observers) observer.accept(updated);
    }
}
