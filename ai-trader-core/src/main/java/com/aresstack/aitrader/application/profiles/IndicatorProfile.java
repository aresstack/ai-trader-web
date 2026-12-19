package com.aresstack.aitrader.application.profiles;

import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.application.workspace.PanelSettings.OverlaySpec;

import java.util.List;
import java.util.Objects;

/**
 * A named, reusable group of indicators. The list keeps the order of the indicators and thus of
 * their panes below the chart; each entry carries its parameters and display options verbatim,
 * so the core does not need to know the indicator catalogue and entries a newer version wrote
 * survive a round trip unchanged.
 */
public record IndicatorProfile(String id, String name, List<OverlaySpec> indicators) {
    public IndicatorProfile {
        Objects.requireNonNull(id, "id");
        name = normaliseName(name);
        indicators = indicators == null ? List.of() : List.copyOf(indicators);
    }

    public IndicatorProfile withName(String value) {
        return new IndicatorProfile(id, value, indicators);
    }

    public IndicatorProfile withIndicators(List<OverlaySpec> value) {
        return new IndicatorProfile(id, name, value);
    }

    /** Replace only the indicators; range, period, style, volume and comparisons stay as they are. */
    public ChartSettings applyTo(ChartSettings settings) {
        return (settings == null ? ChartSettings.defaults() : settings).withOverlays(indicators);
    }

    static String normaliseName(String value) {
        String stripped = value == null ? "" : value.strip();
        if (stripped.isEmpty()) throw new IllegalArgumentException("Bitte einen Profilnamen eingeben.");
        return stripped;
    }
}
