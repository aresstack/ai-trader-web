package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.conditions.ListCondition;
import com.aresstack.aitrader.domain.alerts.conditions.UnknownCondition;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The kinds of alarms the program offers, in the order in which they are offered. A feature adds its own with
 * one line; the window, the input strip, the storage and the advisors' tools then know it.
 */
public final class AlertKinds {
    private final List<AlertKind> kinds = new CopyOnWriteArrayList<>();

    /** Adds a kind; one with the same id replaces the earlier one in its place. */
    public synchronized AlertKinds register(AlertKind kind) {
        for (int i = 0; i < kinds.size(); i++) {
            if (kinds.get(i).id().equals(kind.id())) {
                kinds.set(i, kind);
                return this;
            }
        }
        kinds.add(kind);
        return this;
    }

    public List<AlertKind> all() {
        return List.copyOf(kinds);
    }

    public Optional<AlertKind> find(String id) {
        return kinds.stream().filter(kind -> kind.id().equals(id)).findFirst();
    }

    /**
     * Makes a condition from what a user or a model entered.
     *
     * @throws IllegalArgumentException with a message for the user
     */
    public AlertCondition create(String kind, Map<String, String> settings) {
        return find(kind).orElseThrow(() -> new IllegalArgumentException("Diese Alarmart gibt es nicht: " + kind)).read(settings);
    }

    /** What earlier versions stored: they wrote 1.234 for a price of one euro and a bit, which reads as a thousand. */
    private static Map<String, String> exact(AlertKind kind, Map<String, String> stored) {
        Map<String, String> settings = new HashMap<>(stored);
        for (AlertField field : kind.fields()) {
            if (field.type() != AlertField.Type.PRICE && field.type() != AlertField.Type.NUMBER) continue;
            settings.computeIfPresent(field.name(), (name, value) -> value.matches("\\d{1,3}\\.\\d{3}") ? value + "0" : value);
        }
        return settings;
    }

    /** Makes a condition from what is stored; what cannot be read is kept as it is and never goes off. */
    AlertCondition restore(String kind, Map<String, String> settings) {
        try {
            if (kind.equals(ListCondition.KIND)) return ListCondition.read(settings, this::restore);
            return find(kind).map(known -> known.read(exact(known, settings))).orElseGet(() -> new UnknownCondition(kind, settings, "Diese Alarmart kennt das Programm nicht."));
        } catch (RuntimeException unreadable) {
            return new UnknownCondition(kind, settings, unreadable.getMessage());
        }
    }

    /** The same condition, or the real one for what could not be read so far: its kind may have come since, e.g. from a feature that was installed later. */
    AlertCondition renewed(AlertCondition condition) {
        if (condition instanceof ListCondition whole) {
            AlertCondition each = renewed(whole.each());
            return each == whole.each() ? whole : new ListCondition(whole.list(), whole.name(), each);
        }
        return condition instanceof UnknownCondition unknown && find(unknown.kind()).isPresent() ? restore(unknown.kind(), unknown.settings()) : condition;
    }
}
