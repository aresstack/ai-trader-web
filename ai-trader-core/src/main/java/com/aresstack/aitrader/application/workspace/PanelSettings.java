package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;

import java.math.BigDecimal;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Typed, persistable settings of one panel. */
public sealed interface PanelSettings permits PanelSettings.ChartSettings, PanelSettings.NewsSettings,
        PanelSettings.TimeAndSalesSettings, PanelSettings.NoSettings {

    /** Indicator or drawing placed over the price series; computed later by the analysis module. */
    record OverlaySpec(String type, Map<String, String> parameters) {
        public OverlaySpec {
            Objects.requireNonNull(type, "type");
            parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
        }
    }

    /** Second listing drawn normalised against the main series. */
    record ComparisonSpec(String listingId, String label) {
        public ComparisonSpec {
            Objects.requireNonNull(listingId, "listingId");
            label = label == null ? listingId : label;
        }
    }

    record ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                         List<OverlaySpec> overlays, List<ComparisonSpec> comparisons) implements PanelSettings {
        public ChartSettings {
            range = range == null ? ChartRange.FIVE_DAYS : range;
            period = period == null || !range.periods().contains(period) ? range.periods().get(0) : period;
            style = style == null ? ChartStyle.CANDLESTICK : style;
            overlays = overlays == null ? List.of() : List.copyOf(overlays);
            comparisons = comparisons == null ? List.of() : List.copyOf(comparisons);
        }

        public static ChartSettings defaults() {
            return new ChartSettings(ChartRange.FIVE_DAYS, AggregationPeriod.FIVE_MINUTES, ChartStyle.CANDLESTICK,
                    true, List.of(), List.of());
        }

        public ChartSettings withRange(ChartRange value) {
            return new ChartSettings(value, period, style, showVolume, overlays, comparisons);
        }

        public ChartSettings withPeriod(AggregationPeriod value) {
            return new ChartSettings(range, value, style, showVolume, overlays, comparisons);
        }

        public ChartSettings withStyle(ChartStyle value) {
            return new ChartSettings(range, period, value, showVolume, overlays, comparisons);
        }

        public ChartSettings withShowVolume(boolean value) {
            return new ChartSettings(range, period, style, value, overlays, comparisons);
        }

        /** Replace the indicator list; the analysis module interprets the specs. */
        public ChartSettings withOverlays(List<OverlaySpec> value) {
            return new ChartSettings(range, period, style, showVolume, value, comparisons);
        }
    }

    record NewsSettings(boolean onlySelectedInstrument) implements PanelSettings {
    }

    /**
     * Time window and minimum trade size of a Time-&amp;-Sales panel.
     *
     * @param minimumSize smallest trade size shown; zero shows every trade
     */
    record TimeAndSalesSettings(TimeAndSalesWindow window, BigDecimal minimumSize) implements PanelSettings {
        public TimeAndSalesSettings {
            window = window == null ? TimeAndSalesWindow.TODAY : window;
            minimumSize = minimumSize == null || minimumSize.signum() < 0 ? BigDecimal.ZERO : minimumSize;
        }

        public static TimeAndSalesSettings defaults() {
            return new TimeAndSalesSettings(TimeAndSalesWindow.TODAY, BigDecimal.ZERO);
        }
    }

    record NoSettings() implements PanelSettings {
        public static final NoSettings INSTANCE = new NoSettings();
    }

    static PanelSettings defaultsFor(PanelKind kind) {
        return switch (kind) {
            case CHART -> ChartSettings.defaults();
            case NEWS -> new NewsSettings(true);
            case TIME_AND_SALES -> TimeAndSalesSettings.defaults();
            default -> NoSettings.INSTANCE;
        };
    }
}
