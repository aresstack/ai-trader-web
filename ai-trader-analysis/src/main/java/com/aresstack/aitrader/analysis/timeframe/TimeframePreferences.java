package com.aresstack.aitrader.analysis.timeframe;

import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * The user's choice of which timeframes the multi-timeframe chart shows and in which colours.
 * The built-in ladder with its spectrum colours is the default; any step may be switched off
 * and any colour replaced. Immutable; the desktop keeps and persists the current value.
 *
 * @param enabled timeframes that are requested and drawn
 * @param colours hex colour per timeframe; a missing entry means the timeframe's default colour
 */
public record TimeframePreferences(Set<Timeframe> enabled, Map<Timeframe, String> colours,
                                   Set<com.aresstack.aitrader.analysis.reference.AnalysisLayer> layers) {
    /** With the default reference layers. */
    public TimeframePreferences(Set<Timeframe> enabled, Map<Timeframe, String> colours) {
        this(enabled, colours, com.aresstack.aitrader.analysis.reference.AnalysisLayer.defaults());
    }

    public TimeframePreferences {
        layers = layers == null ? EnumSet.noneOf(com.aresstack.aitrader.analysis.reference.AnalysisLayer.class)
                : layers.isEmpty() ? EnumSet.noneOf(com.aresstack.aitrader.analysis.reference.AnalysisLayer.class) : EnumSet.copyOf(layers);
        layers = Collections.unmodifiableSet(layers);
        enabled = enabled == null || enabled.isEmpty() ? EnumSet.noneOf(Timeframe.class) : EnumSet.copyOf(enabled);
        enabled = Collections.unmodifiableSet(enabled);
        Map<Timeframe, String> copy = new EnumMap<>(Timeframe.class);
        if (colours != null) {
            colours.forEach((timeframe, colour) -> {
                if (timeframe != null && colour != null && !colour.isBlank() && !colour.equalsIgnoreCase(timeframe.colour())) {
                    copy.put(timeframe, normalise(colour));
                }
            });
        }
        colours = Collections.unmodifiableMap(copy);
    }

    /** Every timeframe in its built-in colour. */
    public static TimeframePreferences defaults() {
        return new TimeframePreferences(EnumSet.allOf(Timeframe.class), Map.of());
    }

    public boolean enabled(Timeframe timeframe) {
        return enabled.contains(timeframe);
    }

    /** The colour to draw with: the user's or the built-in one. */
    public String colour(Timeframe timeframe) {
        return colours.getOrDefault(timeframe, timeframe.colour());
    }

    /** Enabled timeframes longest first, i.e. the legend order. */
    public List<Timeframe> enabledLongestFirst() {
        return Timeframe.longestFirst().stream().filter(this::enabled).toList();
    }

    public boolean isDefault() {
        return enabled.size() == Timeframe.values().length && colours.isEmpty()
                && layers.equals(com.aresstack.aitrader.analysis.reference.AnalysisLayer.defaults());
    }

    public boolean layer(com.aresstack.aitrader.analysis.reference.AnalysisLayer layer) {
        return layers.contains(layer);
    }

    public TimeframePreferences withLayer(com.aresstack.aitrader.analysis.reference.AnalysisLayer layer, boolean value) {
        Set<com.aresstack.aitrader.analysis.reference.AnalysisLayer> next = layers.isEmpty()
                ? EnumSet.noneOf(com.aresstack.aitrader.analysis.reference.AnalysisLayer.class) : EnumSet.copyOf(layers);
        if (value) next.add(layer);
        else next.remove(layer);
        return new TimeframePreferences(enabled, colours, next);
    }

    public TimeframePreferences withEnabled(Timeframe timeframe, boolean value) {
        Objects.requireNonNull(timeframe, "timeframe");
        Set<Timeframe> next = enabled.isEmpty() ? EnumSet.noneOf(Timeframe.class) : EnumSet.copyOf(enabled);
        if (value) next.add(timeframe);
        else next.remove(timeframe);
        return new TimeframePreferences(next, colours, layers);
    }

    public TimeframePreferences withColour(Timeframe timeframe, String colour) {
        Objects.requireNonNull(timeframe, "timeframe");
        Map<Timeframe, String> next = new EnumMap<>(Timeframe.class);
        next.putAll(colours);
        if (colour == null || colour.isBlank()) next.remove(timeframe);
        else next.put(timeframe, colour);
        return new TimeframePreferences(enabled, next, layers);
    }

    /** Accept "#rrggbb", "rrggbb" and "#rrggbbaa"; anything else is handed back unchanged. */
    static String normalise(String colour) {
        String text = colour.strip();
        if (text.matches("[0-9a-fA-F]{6}([0-9a-fA-F]{2})?")) text = "#" + text;
        return text.toUpperCase().replace("#", "#");
    }
}
