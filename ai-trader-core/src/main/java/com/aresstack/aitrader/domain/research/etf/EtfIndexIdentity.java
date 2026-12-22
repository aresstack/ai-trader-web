package com.aresstack.aitrader.domain.research.etf;

import java.util.List;
import java.util.Locale;

/**
 * The index a fund tracks, split into the index family and everything that makes it a different
 * index: "MSCI World ex USA" is the family {@code MSCI World} with the modifier {@code ex USA}
 * and therefore not the MSCI World itself.
 *
 * @param family    stable id of the family, e.g. {@code MSCI_WORLD}; empty when no known family was recognised
 * @param label     the family's name for display
 * @param modifiers additions that change the index, in the order they were read; empty for the plain index
 * @param text      the text the identity was read from
 */
public record EtfIndexIdentity(String family, String label, List<String> modifiers, String text) {
    public EtfIndexIdentity {
        family = family == null ? "" : family;
        label = label == null ? "" : label;
        modifiers = modifiers == null ? List.of() : List.copyOf(modifiers);
        text = text == null ? "" : text;
    }

    public static EtfIndexIdentity unknown(String text) {
        return new EtfIndexIdentity("", "", List.of(), text);
    }

    public boolean known() {
        return !family.isEmpty();
    }

    /** Whether this is exactly the wanted index: same family and the same additions, in any order and case. */
    public boolean sameIndex(String wantedFamily, List<String> wantedModifiers) {
        if (!known() || !family.equals(wantedFamily)) return false;
        return normalised(modifiers).equals(normalised(wantedModifiers == null ? List.of() : wantedModifiers));
    }

    private static List<String> normalised(List<String> values) {
        return values.stream().map(value -> value.toLowerCase(Locale.ROOT).strip()).sorted().toList();
    }

    /** Family and additions as one name, e.g. "MSCI World ex USA". */
    public String display() {
        if (!known()) return text.isEmpty() ? "unbekannt" : text;
        return modifiers.isEmpty() ? label : label + " " + String.join(" ", modifiers);
    }
}
