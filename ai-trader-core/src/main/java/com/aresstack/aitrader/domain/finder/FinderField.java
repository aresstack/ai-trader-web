package com.aresstack.aitrader.domain.finder;

import java.util.List;
import java.util.Objects;

/**
 * One filter of a provider's finder form, exactly as the provider offers it: its label, its
 * input type and, for choices, the provider's options. The UI renders these generically, so a
 * new provider filter appears without an AiTrader release.
 *
 * @param name    the provider's parameter name, stable key for {@link FinderQuery}
 * @param label   the provider's label, e.g. "Emittent"
 * @param type    how the user enters the value
 * @param options choices for {@link Type#CHOICE} and {@link Type#MULTI_CHOICE}; empty otherwise
 * @param unit    unit shown next to a number, e.g. "%" or "EUR"; empty when none
 * @param group   the provider's section heading the field sits under; empty when none
 * @param preset  the provider's preselected value, empty when none
 */
public record FinderField(String name, String label, Type type, List<FinderOption> options, String unit, String group, String preset) {
    /**
     * How a value is entered. A {@code NUMBER} may carry comparator options (">", "<", "=")
     * which the provider expects in a sibling parameter: the {@link #COMPARATOR} suffix replaces
     * the {@link #VALUE} suffix of the field name. {@code HIDDEN} fields are provider constants
     * the query must carry but no one edits.
     */
    public enum Type { TEXT, NUMBER, RANGE, CHOICE, MULTI_CHOICE, FLAG, UNDERLYING, DATE, HIDDEN }

    public FinderField {
        Objects.requireNonNull(name, "name");
        label = label == null || label.isBlank() ? name : label;
        type = type == null ? Type.TEXT : type;
        options = options == null ? List.of() : List.copyOf(options);
        unit = unit == null ? "" : unit;
        group = group == null ? "" : group;
        preset = preset == null ? "" : preset;
    }

    /** A range is sent as two parameters; the provider names them {@code name} plus these suffixes. */
    public static final String FROM = "_FROM";
    public static final String TO = "_TO";
    /** A compared number is sent as value plus comparator; the provider names them with these suffixes. */
    public static final String VALUE = "_VALUE";
    public static final String COMPARATOR = "_COMPARATOR";

    /** True when the user edits this field; hidden constants are carried silently. */
    public boolean editable() {
        return type != Type.HIDDEN;
    }
}
