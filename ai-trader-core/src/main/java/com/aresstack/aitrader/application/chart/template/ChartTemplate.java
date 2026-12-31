package com.aresstack.aitrader.application.chart.template;

import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;

import java.util.Collection;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * How a chart looks, under a name: applied to any other chart it shows the same there, whatever its security.
 *
 * <p>A template can leave out parts, e.g. hold indicators alone. What it leaves out stays in a chart as it is. The
 * indicators are kept as the chart writes them, so what a newer version wrote survives a round trip unchanged.
 *
 * @param settings only what belongs to {@code parts} counts
 */
public record ChartTemplate(String id, String name, Set<Part> parts, ChartSettings settings) {
    public enum Part {
        /** The indicators with their parameters, colours and tones, and the volume. */
        INDICATORS("Indikatoren"),
        /** Candles or a line, comparisons, patterns and the contributions of an index's members. */
        LOOK("Darstellung"),
        TIME("Zeitraum");

        private final String label;

        Part(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** What a new chart shows as long as the user wants nothing else. It is always there and cannot be changed. */
    public static final ChartTemplate STANDARD = new ChartTemplate("", "Standard", EnumSet.allOf(Part.class), ChartSettings.defaults());

    public ChartTemplate {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(settings, "settings");
        name = nameOf(name);
        if (parts == null || parts.isEmpty()) throw new IllegalArgumentException("Eine Vorlage braucht mindestens einen Teil.");
        parts = Set.copyOf(parts);
        // Which view a window shows and whether a warrant shows its own price belong to the window.
        settings = settings.withAnalysis(false).withProductPrices(false);
    }

    public ChartTemplate withName(String value) {
        return new ChartTemplate(id, value, parts, settings);
    }

    public ChartTemplate withSettings(ChartSettings value) {
        return new ChartTemplate(id, name, parts, value);
    }

    /** A chart with this template: only the parts it holds are replaced. */
    public ChartSettings applyTo(ChartSettings chart) {
        ChartSettings next = chart == null ? ChartSettings.defaults() : chart;
        if (parts.contains(Part.TIME)) next = next.withRange(settings.range()).withPeriod(settings.period());
        if (parts.contains(Part.INDICATORS)) next = next.withOverlays(settings.overlays()).withShowVolume(settings.showVolume());
        if (parts.contains(Part.LOOK)) {
            next = next.withStyle(settings.style()).withComparisons(settings.comparisons()).withContributions(settings.contributions())
                    .withPatterns(settings.patterns()).withPatternsHidden(settings.patternsHidden())
                    .withPatternFilter(settings.patternFilter()).withPatternLines(settings.patternLines());
        }
        return next;
    }

    /** Whether a chart looks like this already. */
    public boolean matches(ChartSettings chart) {
        return chart != null && applyTo(chart).equals(chart);
    }

    static String nameOf(String value) {
        String stripped = value == null ? "" : value.strip();
        if (stripped.isEmpty()) throw new IllegalArgumentException("Bitte einen Namen für die Vorlage eingeben.");
        return stripped;
    }

    static Set<Part> partsOf(Collection<Part> parts) {
        return parts == null || parts.isEmpty() ? Set.of() : EnumSet.copyOf(parts);
    }
}
