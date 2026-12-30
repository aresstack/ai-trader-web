package com.aresstack.aitrader.domain.alerts;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * One setting of a kind of alarm, described so that the input strip and the advisors' tools can ask for it
 * without knowing the kind.
 *
 * @param name    the name in {@link AlertCondition#settings()}
 * @param label   in front of the field, or as its prompt
 * @param type    what is entered
 * @param choices for {@link Type#CHOICE} only
 * @param preset  what stands there at first; empty when the user has to enter something
 * @param unit    behind the field: "%", "€" follows from the security and is left empty
 * @param presets what stands there instead while another field has a certain value: "70" for {@code side=above}
 */
public record AlertField(String name, String label, Type type, List<Choice> choices, String preset, String unit, Map<String, String> presets) {
    public enum Type {
        PRICE, NUMBER, TEXT, CHOICE,
        /** A moment: "14:30", "morgen 9:00", "in 20 Minuten", or as ISO 8601. */
        TIME
    }

    /** One entry of a drop-down. */
    public record Choice(String value, String label) {
        @Override public String toString() {
            return label;
        }
    }

    public AlertField {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        label = label == null ? "" : label;
        choices = choices == null ? List.of() : List.copyOf(choices);
        preset = preset == null ? "" : preset;
        unit = unit == null ? "" : unit;
        presets = presets == null ? Map.of() : Map.copyOf(presets);
    }

    public AlertField(String name, String label, Type type, List<Choice> choices, String preset, String unit) {
        this(name, label, type, choices, preset, unit, Map.of());
    }

    /** Another preset for the time in which the field {@code other} has that value. */
    public AlertField presetWhen(String other, String value, String preset) {
        Map<String, String> all = new HashMap<>(presets);
        all.put(other + "=" + value, preset);
        return new AlertField(name, label, type, choices, this.preset, unit, all);
    }

    public static AlertField price(String name, String label) {
        return new AlertField(name, label, Type.PRICE, List.of(), "", "");
    }

    public static AlertField number(String name, String label, String preset, String unit) {
        return new AlertField(name, label, Type.NUMBER, List.of(), preset, unit);
    }

    public static AlertField text(String name, String label, String preset) {
        return new AlertField(name, label, Type.TEXT, List.of(), preset, "");
    }

    public static AlertField time(String name, String label) {
        return new AlertField(name, label, Type.TIME, List.of(), "", "");
    }

    public static AlertField choice(String name, String label, String preset, Choice... choices) {
        return new AlertField(name, label, Type.CHOICE, List.of(choices), preset, "");
    }

    public static Choice option(String value, String label) {
        return new Choice(value, label);
    }
}
