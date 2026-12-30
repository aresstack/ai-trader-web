package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;

import java.math.BigDecimal;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** Typed, persistable settings of one panel. */
public sealed interface PanelSettings permits PanelSettings.ChartSettings, PanelSettings.NewsSettings,
        PanelSettings.TimeAndSalesSettings, PanelSettings.WatchlistSettings, PanelSettings.NoSettings {

    /** Indicator or drawing placed over the price series; computed later by the analysis module. */
    /**
     * One configured indicator of a chart window.
     *
     * @param hidden true while the indicator stays configured but is not drawn (quick bar click)
     * @param colour the user's hex colour, empty for the indicator's built-in colour
     */
    record OverlaySpec(String type, Map<String, String> parameters, boolean hidden, String colour, String sound) {
        public OverlaySpec {
            Objects.requireNonNull(type, "type");
            parameters = parameters == null ? Map.of() : Map.copyOf(parameters);
            colour = colour == null ? "" : colour.strip();
            sound = sound == null ? "" : sound.strip();
        }

        /** Without a sound. */
        public OverlaySpec(String type, Map<String, String> parameters, boolean hidden, String colour) {
            this(type, parameters, hidden, colour, "");
        }

        public OverlaySpec(String type, Map<String, String> parameters) {
            this(type, parameters, false, "");
        }

        public OverlaySpec withHidden(boolean value) {
            return new OverlaySpec(type, parameters, value, colour, sound);
        }

        public OverlaySpec withColour(String value) {
            return new OverlaySpec(type, parameters, hidden, value, sound);
        }

        /** The sound the indicator makes when its signal appears, as the chart names it; empty for none. */
        public OverlaySpec withSound(String value) {
            return new OverlaySpec(type, parameters, hidden, colour, value);
        }

        /** The indicator without its presentation state, for comparing configurations. */
        public OverlaySpec plain() {
            return new OverlaySpec(type, parameters);
        }
    }

    /**
     * A second security drawn over the candles in percent. Which venue its prices come from follows from the
     * chart, so it is not part of the choice.
     *
     * @param subject the security's id at the broker, or an id starting with {@code @} for one that follows the
     *                charted security, e.g. the index of its market
     * @param label   its short name, shown until the security is found again; empty when nothing is known yet
     * @param colour  the user's hex colour, empty for the chart's own
     * @param hidden  true while it stays chosen but is not drawn
     */
    record ComparisonSpec(String subject, String label, String colour, boolean hidden) {
        /** More lines than that nobody can tell apart, and the candles would drown in them. */
        public static final int MOST = 3;

        public ComparisonSpec {
            Objects.requireNonNull(subject, "subject");
            label = label == null ? "" : label.strip();
            colour = colour == null ? "" : colour.strip();
        }

        public ComparisonSpec(String subject, String label) {
            this(subject, label, "", false);
        }

        public ComparisonSpec withLabel(String value) {
            return new ComparisonSpec(subject, value, colour, hidden);
        }

        public ComparisonSpec withColour(String value) {
            return new ComparisonSpec(subject, label, value, hidden);
        }

        public ComparisonSpec withHidden(boolean value) {
            return new ComparisonSpec(subject, label, colour, value);
        }
    }

    /**
     * Settings of one chart window.
     *
     * @param analysis true while the window shows the multi-timeframe analysis instead of the chart;
     *                 the chart's own settings stay untouched meanwhile
     */
    record ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                         List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                         boolean contributions, List<String> patterns, boolean patternsHidden, String patternFilter,
                         int patternLines) implements PanelSettings {
        public ChartSettings {
            range = range == null ? ChartRange.DEFAULT : range;
            period = period != null && range.periods().contains(period) ? period
                    : range == ChartRange.DEFAULT ? ChartRange.DEFAULT_PERIOD : range.periods().get(0);
            style = style == null ? ChartStyle.CANDLESTICK : style;
            overlays = overlays == null ? List.of() : List.copyOf(overlays);
            comparisons = comparisons == null ? List.of() : List.copyOf(comparisons.size() > ComparisonSpec.MOST
                    ? comparisons.subList(0, ComparisonSpec.MOST) : comparisons);
            patterns = patterns == null ? null : List.copyOf(patterns);
            patternLines = Math.max(0, Math.min(100, patternLines));
        }

        /** With the lines of formations left out until the mouse points at them. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                             boolean contributions, List<String> patterns, boolean patternsHidden, String patternFilter) {
            this(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, 0);
        }

        /** With every recognised formation drawn, whatever its state. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                             boolean contributions, List<String> patterns, boolean patternsHidden) {
            this(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, null);
        }

        /** With the patterns shown. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                             boolean contributions, List<String> patterns) {
            this(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, false);
        }

        /** With the default pattern selection. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                             boolean contributions) {
            this(range, period, style, showVolume, overlays, comparisons, analysis, contributions, null);
        }

        /** Without the index contributions under the chart. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis) {
            this(range, period, style, showVolume, overlays, comparisons, analysis, false);
        }

        /** The classic chart view. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons) {
            this(range, period, style, showVolume, overlays, comparisons, false);
        }

        public static ChartSettings defaults() {
            return new ChartSettings(ChartRange.DEFAULT, ChartRange.DEFAULT_PERIOD, ChartStyle.CANDLESTICK,
                    true, List.of(), List.of(), false, false, null);
        }

        public ChartSettings withRange(ChartRange value) {
            return new ChartSettings(value, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        public ChartSettings withPeriod(AggregationPeriod value) {
            return new ChartSettings(range, value, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        public ChartSettings withStyle(ChartStyle value) {
            return new ChartSettings(range, period, value, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        public ChartSettings withShowVolume(boolean value) {
            return new ChartSettings(range, period, style, value, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        /** Replace the indicator list; the analysis module interprets the specs. */
        public ChartSettings withOverlays(List<OverlaySpec> value) {
            return new ChartSettings(range, period, style, showVolume, value, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        /** Replace the securities drawn over the candles in percent. */
        public ChartSettings withComparisons(List<ComparisonSpec> value) {
            return new ChartSettings(range, period, style, showVolume, overlays, value, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        /** Switch the window between chart and multi-timeframe analysis. */
        public ChartSettings withAnalysis(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, value, contributions, patterns, patternsHidden, patternFilter, patternLines);
        }

        /** Show or hide the index contributions under the chart of an index. */
        public ChartSettings withContributions(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, value, patterns, patternsHidden, patternFilter, patternLines);
        }

        /**
         * Choose the patterns the chart recognises and marks, by their ids; {@code null} is the
         * default selection, an empty list switches the recognition off.
         */
        public ChartSettings withPatterns(List<String> value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, value, patternsHidden, patternFilter, patternLines);
        }

        /** Hide every pattern at once without losing the selection, or show them again. */
        public ChartSettings withPatternsHidden(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, value, patternFilter, patternLines);
        }

        /** Which formations are drawn by their state; null draws all of them. */
        public ChartSettings withPatternFilter(String value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, value, patternLines);
        }

        /**
         * How visible the lines of formations are while nothing points at them, in percent: 0 leaves
         * them out, which is the default, 100 draws them as clearly as under the mouse.
         */
        public ChartSettings withPatternLines(int value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden,
                    patternFilter, value);
        }
    }

    /**
     * Filters of one news panel. Empty source or country sets mean "all"; an empty string inside a set
     * selects headlines without that metadata.
     */
    record NewsSettings(boolean onlySelectedInstrument, NewsPeriod period, Set<String> sources,
                        Set<String> countries) implements PanelSettings {
        public NewsSettings {
            period = period == null ? NewsPeriod.ALL : period;
            sources = sources == null ? Set.of() : Set.copyOf(sources);
            countries = countries == null ? Set.of() : Set.copyOf(countries);
        }

        public NewsSettings(boolean onlySelectedInstrument) {
            this(onlySelectedInstrument, NewsPeriod.ALL, Set.of(), Set.of());
        }

        public NewsSettings withOnlySelectedInstrument(boolean value) {
            return new NewsSettings(value, period, sources, countries);
        }

        public NewsSettings withPeriod(NewsPeriod value) {
            return new NewsSettings(onlySelectedInstrument, value, sources, countries);
        }

        public NewsSettings withSources(Set<String> value) {
            return new NewsSettings(onlySelectedInstrument, period, value, countries);
        }

        public NewsSettings withCountries(Set<String> value) {
            return new NewsSettings(onlySelectedInstrument, period, sources, value);
        }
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

    /** Position, visibility and width of one quote table column; the list order is the column order. */
    record ColumnLayout(String id, boolean visible, double width) {
        public ColumnLayout {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * Layout of one watchlist view: shown list, columns, sorting and collapsed groups. Several
     * watchlist views keep their own layout; entries and groups belong to the watchlist itself.
     *
     * @param watchlistId   list shown by this view; null for the first list
     * @param sortColumn    column id the rows are sorted by; null keeps the list order
     * @param collapsedGroups groups shown folded in this view
     */
    record WatchlistSettings(String watchlistId, List<ColumnLayout> columns, String sortColumn,
                             boolean sortAscending, List<String> collapsedGroups) implements PanelSettings {
        public static final double MIN_WIDTH = 24;
        public static final double MAX_WIDTH = 600;

        public WatchlistSettings {
            watchlistId = watchlistId == null || watchlistId.isBlank() ? null : watchlistId;
            columns = normalise(columns);
            sortColumn = QuoteColumn.parse(sortColumn).map(QuoteColumn::id).orElse(null);
            collapsedGroups = collapsedGroups == null ? List.of()
                    : List.copyOf(new LinkedHashSet<>(collapsedGroups.stream().filter(Objects::nonNull).toList()));
        }

        public static WatchlistSettings defaults() {
            return new WatchlistSettings(null, List.of(), null, true, List.of());
        }

        /** Known columns once each in stored order; columns added by later versions follow hidden. */
        private static List<ColumnLayout> normalise(List<ColumnLayout> stored) {
            List<ColumnLayout> result = new ArrayList<>();
            Set<QuoteColumn> seen = EnumSet.noneOf(QuoteColumn.class);
            boolean fresh = stored == null || stored.isEmpty();
            for (ColumnLayout layout : fresh ? List.<ColumnLayout>of() : stored) {
                if (layout == null) continue;
                QuoteColumn column = QuoteColumn.parse(layout.id()).orElse(null);
                if (column == null || !seen.add(column)) continue;
                result.add(new ColumnLayout(column.id(), layout.visible() || !column.hideable(), width(column, layout.width())));
            }
            for (QuoteColumn column : QuoteColumn.values()) {
                if (seen.contains(column)) continue;
                boolean visible = !column.hideable() || (fresh && column.defaultVisible());
                result.add(new ColumnLayout(column.id(), visible, column.defaultWidth()));
            }
            return List.copyOf(result);
        }

        private static double width(QuoteColumn column, double value) {
            if (!(value > 0) || Double.isInfinite(value)) return column.defaultWidth();
            return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, value));
        }

        public List<QuoteColumn> visibleColumns() {
            return columns.stream().filter(ColumnLayout::visible)
                    .map(layout -> QuoteColumn.parse(layout.id()).orElseThrow()).toList();
        }

        public WatchlistSettings withWatchlist(String value) {
            return new WatchlistSettings(value, columns, sortColumn, sortAscending, collapsedGroups);
        }

        public WatchlistSettings withColumns(List<ColumnLayout> value) {
            return new WatchlistSettings(watchlistId, value, sortColumn, sortAscending, collapsedGroups);
        }

        /** Show or hide one column; the name column stays visible. */
        public WatchlistSettings withColumnVisible(QuoteColumn column, boolean visible) {
            List<ColumnLayout> updated = new ArrayList<>();
            for (ColumnLayout layout : columns) {
                updated.add(layout.id().equals(column.id()) ? new ColumnLayout(layout.id(), visible, layout.width()) : layout);
            }
            return withColumns(updated);
        }

        public WatchlistSettings withSort(String column, boolean ascending) {
            return new WatchlistSettings(watchlistId, columns, column, ascending, collapsedGroups);
        }

        public WatchlistSettings withGroupCollapsed(String group, boolean collapsed) {
            List<String> updated = new ArrayList<>(collapsedGroups);
            updated.remove(group);
            if (collapsed) updated.add(group);
            return new WatchlistSettings(watchlistId, columns, sortColumn, sortAscending, updated);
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
            case WATCHLIST -> WatchlistSettings.defaults();
            default -> NoSettings.INSTANCE;
        };
    }
}
