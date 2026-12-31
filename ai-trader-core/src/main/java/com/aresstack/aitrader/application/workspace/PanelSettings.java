package com.aresstack.aitrader.application.workspace;

import com.aresstack.aitrader.application.timesales.TradeFilter;
import com.aresstack.aitrader.application.watchlist.QuoteColumn;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;
import com.aresstack.aitrader.application.news.story.StoryFilter;
import com.aresstack.aitrader.domain.NewsPeriod;
import com.aresstack.aitrader.domain.TimeAndSalesWindow;


import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;

/** Typed, persistable settings of one panel. */
public sealed interface PanelSettings permits PanelSettings.ChartSettings, PanelSettings.NewsSettings,
        PanelSettings.TimeAndSalesSettings, PanelSettings.WatchlistSettings, PanelSettings.CompanySettings, PanelSettings.NoSettings {

    /** What a window is set to once the user gives it an instrument: whatever it showed so far, it is about that one then. */
    default PanelSettings turnedToInstrument() {
        return this;
    }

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
     * @param productPrices with a warrant or a certificate chosen the window shows its own prices, as every chart does at
     *                 first; otherwise those of the share behind it
     */
    record ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                         List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                         boolean contributions, List<String> patterns, boolean patternsHidden, String patternFilter,
                         int patternLines, boolean productPrices) implements PanelSettings {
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

        /** With the prices of a warrant or a certificate itself. */
        public ChartSettings(ChartRange range, AggregationPeriod period, ChartStyle style, boolean showVolume,
                             List<OverlaySpec> overlays, List<ComparisonSpec> comparisons, boolean analysis,
                             boolean contributions, List<String> patterns, boolean patternsHidden, String patternFilter, int patternLines) {
            this(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter,
                    patternLines, true);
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
            return new ChartSettings(value, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        public ChartSettings withPeriod(AggregationPeriod value) {
            return new ChartSettings(range, value, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        public ChartSettings withStyle(ChartStyle value) {
            return new ChartSettings(range, period, value, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        public ChartSettings withShowVolume(boolean value) {
            return new ChartSettings(range, period, style, value, overlays, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        /** Replace the indicator list; the analysis module interprets the specs. */
        public ChartSettings withOverlays(List<OverlaySpec> value) {
            return new ChartSettings(range, period, style, showVolume, value, comparisons, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        /** Replace the securities drawn over the candles in percent. */
        public ChartSettings withComparisons(List<ComparisonSpec> value) {
            return new ChartSettings(range, period, style, showVolume, overlays, value, analysis, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        /** Switch the window between chart and multi-timeframe analysis. */
        public ChartSettings withAnalysis(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, value, contributions, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        /** Show or hide the index contributions under the chart of an index. */
        public ChartSettings withContributions(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, value, patterns, patternsHidden, patternFilter, patternLines, productPrices);
        }

        /**
         * Choose the patterns the chart recognises and marks, by their ids; {@code null} is the
         * default selection, an empty list switches the recognition off.
         */
        public ChartSettings withPatterns(List<String> value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, value, patternsHidden, patternFilter, patternLines, productPrices);
        }

        /** Hide every pattern at once without losing the selection, or show them again. */
        public ChartSettings withPatternsHidden(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, value, patternFilter, patternLines, productPrices);
        }

        /** Which formations are drawn by their state; null draws all of them. */
        public ChartSettings withPatternFilter(String value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden, value, patternLines, productPrices);
        }

        /**
         * How visible the lines of formations are while nothing points at them, in percent: 0 leaves
         * them out, which is the default, 100 draws them as clearly as under the mouse.
         */
        public ChartSettings withPatternLines(int value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden,
                    patternFilter, value, productPrices);
        }

        /** Show the prices of a warrant or a certificate itself, or those of the share behind it. */
        public ChartSettings withProductPrices(boolean value) {
            return new ChartSettings(range, period, style, showVolume, overlays, comparisons, analysis, contributions, patterns, patternsHidden,
                    patternFilter, patternLines, value);
        }
    }

    /**
     * What a news window shows, besides the place and the line of business it shares with the windows linked with it
     * ({@link WorkspaceState#scopeOf}).
     *
     * @param scope    whose news: what matters, everything, the user's own securities, the one in the window, or what the
     *                 subscriptions brought
     * @param followed with the subscriptions: the one that was chosen, as {@code NewsSubscription.origin} writes it; empty
     *                 for all of them
     * @param sources  publishers to show; empty for all
     * @param themes   themes to show, as {@code NewsStory} names them; empty for all
     */
    record NewsSettings(StoryFilter.Scope scope, String followed, NewsPeriod period, Set<String> sources, Set<String> themes) implements PanelSettings {
        public NewsSettings {
            scope = scope == null ? StoryFilter.Scope.THIS : scope;
            followed = followed == null || scope != StoryFilter.Scope.FOLLOWED ? "" : followed.strip();
            period = period == null ? NewsPeriod.ALL : period;
            sources = sources == null ? Set.of() : Set.copyOf(sources);
            themes = themes == null ? Set.of() : Set.copyOf(themes);
        }

        public NewsSettings(StoryFilter.Scope scope) {
            this(scope, "", NewsPeriod.ALL, Set.of(), Set.of());
        }

        /** What one subscription brought; empty for all of them. */
        public static NewsSettings following(String origin) {
            return new NewsSettings(StoryFilter.Scope.FOLLOWED, origin, NewsPeriod.ALL, Set.of(), Set.of());
        }

        @Override public NewsSettings turnedToInstrument() {
            return scope == StoryFilter.Scope.THIS ? this : with(StoryFilter.Scope.THIS, "");
        }

        /** Other news through the same filters; {@code origin} counts for the subscriptions only. */
        public NewsSettings with(StoryFilter.Scope other, String origin) {
            return new NewsSettings(other, origin, period, sources, themes);
        }

        public NewsSettings with(NewsPeriod other) {
            return new NewsSettings(scope, followed, other, sources, themes);
        }

        public NewsSettings withSources(Set<String> other) {
            return new NewsSettings(scope, followed, period, other, themes);
        }

        public NewsSettings withThemes(Set<String> other) {
            return new NewsSettings(scope, followed, period, sources, other);
        }
    }

    /** The time a Time-&amp;-Sales panel looks back on, and which trades it shows. */
    record TimeAndSalesSettings(TimeAndSalesWindow window, TradeFilter filter) implements PanelSettings {
        public TimeAndSalesSettings {
            window = window == null ? TimeAndSalesWindow.TODAY : window;
            filter = filter == null ? TradeFilter.ALL : filter;
        }

        public static TimeAndSalesSettings defaults() {
            return new TimeAndSalesSettings(TimeAndSalesWindow.TODAY, TradeFilter.ALL);
        }
    }

    /** Position, visibility and width of one quote table column; the list order is the column order. */
    record ColumnLayout(String id, boolean visible, double width) {
        public ColumnLayout {
            Objects.requireNonNull(id, "id");
        }
    }

    /**
     * Layout of one watchlist view: shown list, view, columns, sorting and collapsed groups. Several
     * watchlist views keep their own layout; entries and groups belong to the watchlist itself.
     *
     * @param watchlistId   list shown by this view; null for the first list
     * @param sortColumn    column id the rows are sorted by; null keeps the list order
     * @param collapsedGroups groups shown folded in this view
     * @param view          how the values are laid out
     * @param line          what the small line of each value shows
     */
    record WatchlistSettings(String watchlistId, List<ColumnLayout> columns, String sortColumn,
                             boolean sortAscending, List<String> collapsedGroups, View view, Line line) implements PanelSettings {
        public static final double MIN_WIDTH = 24;
        public static final double MAX_WIDTH = 600;
        /** Came with the views; layouts stored before do not know it, but shall show it as a new one does. */
        private static final QuoteColumn WITH_THE_VIEWS = QuoteColumn.LINE;
        /** Once the reason to look at a value had a column of its own; now it stands in a small box before the first one. */
        private static final String FORMER_HINT = "hint";

        /** How a watchlist lays out its values. */
        public enum View {
            /** Two lines per value in a narrow window, the table in a wide one. */
            AUTOMATIC("Automatisch"), LINES("Zeilen"), TABLE("Tabelle"), TILES("Kacheln");

            private final String label;

            View(String label) {
                this.label = label;
            }

            public String label() {
                return label;
            }

            public String id() {
                return name().toLowerCase(java.util.Locale.ROOT);
            }

            /** The stored view; the automatic one for anything unknown. */
            public static View parse(String id) {
                for (View view : values()) if (view.id().equals(id)) return view;
                return AUTOMATIC;
            }
        }

        /** What the small line of a value shows. */
        public enum Line {
            DAY("Heute"), WEEKS("Vier Wochen");

            private final String label;

            Line(String label) {
                this.label = label;
            }

            public String label() {
                return label;
            }

            public String id() {
                return name().toLowerCase(java.util.Locale.ROOT);
            }

            public static Line parse(String id) {
                for (Line line : values()) if (line.id().equals(id)) return line;
                return DAY;
            }
        }

        public WatchlistSettings {
            watchlistId = watchlistId == null || watchlistId.isBlank() ? null : watchlistId;
            boolean before = beforeTheViews(columns);
            columns = normalise(columns);
            boolean byHint = FORMER_HINT.equalsIgnoreCase(sortColumn);
            sortColumn = QuoteColumn.parse(sortColumn).filter(QuoteColumn::sortable).map(QuoteColumn::id).orElse(null);
            if (sortColumn == null && (before || byHint)) {
                // Unsorted was how a list came, not what anybody had chosen; now the urgent values come first.
                sortColumn = QuoteColumn.URGENT.id();
                sortAscending = false;
            }
            collapsedGroups = collapsedGroups == null ? List.of()
                    : List.copyOf(new LinkedHashSet<>(collapsedGroups.stream().filter(Objects::nonNull).toList()));
            view = view == null ? View.AUTOMATIC : view;
            line = line == null ? Line.DAY : line;
        }

        /** With the automatic view and the line of the day. */
        public WatchlistSettings(String watchlistId, List<ColumnLayout> columns, String sortColumn, boolean sortAscending,
                                 List<String> collapsedGroups) {
            this(watchlistId, columns, sortColumn, sortAscending, collapsedGroups, View.AUTOMATIC, Line.DAY);
        }

        /** The user's own order, but what needs attention today comes first. */
        public static WatchlistSettings defaults() {
            return new WatchlistSettings(null, List.of(), QuoteColumn.URGENT.id(), false, List.of());
        }

        /** Whether the layout was stored by a version that had neither views nor hints. */
        private static boolean beforeTheViews(List<ColumnLayout> stored) {
            return stored != null && !stored.isEmpty()
                    && stored.stream().noneMatch(layout -> layout != null && QuoteColumn.LINE.id().equalsIgnoreCase(layout.id()));
        }

        /**
         * Known columns once each in stored order; columns added by later versions follow hidden, except those for what the
         * user writes himself, which only show once there is something in them, and the one every list shows from its version
         * on: it stands where a new layout has it. Something always tells which value a row is about: without WKN and ISIN the
         * name stays.
         */
        private static List<ColumnLayout> normalise(List<ColumnLayout> stored) {
            List<ColumnLayout> result = new ArrayList<>();
            Set<QuoteColumn> seen = EnumSet.noneOf(QuoteColumn.class);
            boolean fresh = stored == null || stored.isEmpty();
            boolean beforeTheViews = beforeTheViews(stored);
            boolean withTheHint = !fresh && stored.stream().anyMatch(layout -> layout != null && FORMER_HINT.equalsIgnoreCase(layout.id()));
            for (ColumnLayout layout : fresh ? List.<ColumnLayout>of() : stored) {
                if (layout == null) continue;
                QuoteColumn column = QuoteColumn.parse(layout.id()).orElse(null);
                if (column == null || !seen.add(column)) continue;
                // The venue was shown by default until the line took its place; nobody had chosen it.
                boolean visible = layout.visible() && !(beforeTheViews && column == QuoteColumn.EXCHANGE);
                result.add(new ColumnLayout(column.id(), visible, width(column, layout.width())));
            }
            for (QuoteColumn column : QuoteColumn.values()) {
                if (seen.contains(column)) continue;
                boolean added = !fresh && column == WITH_THE_VIEWS;
                boolean visible = fresh && column.defaultVisible() || added || column.personal();
                ColumnLayout layout = new ColumnLayout(column.id(), visible, column.defaultWidth());
                if (added) result.add(placeOf(column, result), layout);
                else result.add(layout);
            }
            if (withTheHint) behindTheNames(result);
            if (result.stream().noneMatch(layout -> layout.visible() && columnOf(layout).names())) {
                result.replaceAll(layout -> columnOf(layout) == QuoteColumn.NAME ? new ColumnLayout(layout.id(), true, layout.width()) : layout);
            }
            return List.copyOf(result);
        }

        /** As long as the hint was a column, the line stood between the name and the numbers. Whoever has not moved it finds these together now. */
        private static void behindTheNames(List<ColumnLayout> columns) {
            List<QuoteColumn> order = columns.stream().map(WatchlistSettings::columnOf).toList();
            int line = order.indexOf(QuoteColumn.LINE);
            boolean between = line > 0 && line + 2 < order.size() && order.get(line - 1) == QuoteColumn.NAME
                    && order.get(line + 1) == QuoteColumn.WKN && order.get(line + 2) == QuoteColumn.ISIN;
            if (between) columns.add(line + 2, columns.remove(line));
        }

        private static QuoteColumn columnOf(ColumnLayout layout) {
            return QuoteColumn.parse(layout.id()).orElseThrow();
        }

        /** Behind the last of the columns that stand before it in a new layout. */
        private static int placeOf(QuoteColumn column, List<ColumnLayout> columns) {
            int place = 0;
            for (int i = 0; i < columns.size(); i++) {
                QuoteColumn other = columnOf(columns.get(i));
                if (other.ordinal() < column.ordinal() && (columns.get(i).visible() || other.names())) place = i + 1;
            }
            return place;
        }

        private static double width(QuoteColumn column, double value) {
            if (!(value > 0) || Double.isInfinite(value)) return column.defaultWidth();
            return Math.max(MIN_WIDTH, Math.min(MAX_WIDTH, value));
        }

        /** The columns that are there whatever the list holds. */
        public List<QuoteColumn> visibleColumns() {
            return visibleColumns(column -> false);
        }

        /** @param written whether there is anything in a column for what the user writes himself, see {@link QuoteColumn#personal()} */
        public List<QuoteColumn> visibleColumns(Predicate<QuoteColumn> written) {
            return columns.stream().filter(ColumnLayout::visible).map(WatchlistSettings::columnOf).filter(QuoteColumn::shown)
                    .filter(column -> !column.personal() || written.test(column)).toList();
        }

        public WatchlistSettings withWatchlist(String value) {
            return new WatchlistSettings(value, columns, sortColumn, sortAscending, collapsedGroups, view, line);
        }

        public WatchlistSettings withColumns(List<ColumnLayout> value) {
            return new WatchlistSettings(watchlistId, value, sortColumn, sortAscending, collapsedGroups, view, line);
        }

        /** Show or hide one column; the last one that tells which value a row is about stays visible. */
        public WatchlistSettings withColumnVisible(QuoteColumn column, boolean visible) {
            List<ColumnLayout> updated = new ArrayList<>();
            for (ColumnLayout layout : columns) {
                updated.add(layout.id().equals(column.id()) ? new ColumnLayout(layout.id(), visible, layout.width()) : layout);
            }
            return withColumns(updated);
        }

        public WatchlistSettings withSort(String column, boolean ascending) {
            return new WatchlistSettings(watchlistId, columns, column, ascending, collapsedGroups, view, line);
        }

        public WatchlistSettings withGroupCollapsed(String group, boolean collapsed) {
            List<String> updated = new ArrayList<>(collapsedGroups);
            updated.remove(group);
            if (collapsed) updated.add(group);
            return new WatchlistSettings(watchlistId, columns, sortColumn, sortAscending, updated, view, line);
        }

        public WatchlistSettings withView(View value) {
            return new WatchlistSettings(watchlistId, columns, sortColumn, sortAscending, collapsedGroups, value, line);
        }

        public WatchlistSettings withLine(Line value) {
            return new WatchlistSettings(watchlistId, columns, sortColumn, sortAscending, collapsedGroups, view, value);
        }
    }

    /**
     * How a window "Unternehmen" stands; every such window keeps its own.
     *
     * @param tab      the tab in front, one of {@code tabs}
     * @param quarters whether the balance sheet shows the last quarters instead of whole years, where a company reports them
     * @param tabs     the tabs in this window, from left to right; all of them unless the user has taken some out
     */
    record CompanySettings(CompanyTab tab, boolean quarters, List<CompanyTab> tabs) implements PanelSettings, FixedViews {
        public CompanySettings {
            tabs = tabs == null ? List.of() : tabs.stream().filter(Objects::nonNull).distinct().toList();
            if (tabs.isEmpty()) tabs = List.of(CompanyTab.values());
            tab = tab != null && tabs.contains(tab) ? tab : tabs.contains(CompanyTab.PROFILE) ? CompanyTab.PROFILE : tabs.getFirst();
        }

        public CompanySettings(CompanyTab tab, boolean quarters) {
            this(tab, quarters, null);
        }

        public CompanySettings(CompanyTab tab) {
            this(tab, false);
        }

        /** Turned to this tab; the same settings where it does not stand in the window. */
        public CompanySettings withTab(CompanyTab value) {
            return tabs.contains(value) ? new CompanySettings(value, quarters, tabs) : this;
        }

        public CompanySettings withQuarters(boolean value) {
            return new CompanySettings(tab, value, tabs);
        }

        @Override public List<String> allViews() {
            return names(List.of(CompanyTab.values()));
        }

        @Override public List<String> views() {
            return names(tabs);
        }

        @Override public String view() {
            return tab.name();
        }

        @Override public String label(String view) {
            return CompanyTab.valueOf(view).label();
        }

        @Override public CompanySettings withViews(List<String> views, String front) {
            List<CompanyTab> updated = views.stream().map(CompanyTab::valueOf).toList();
            return new CompanySettings(views.contains(front) ? CompanyTab.valueOf(front) : updated.getFirst(), quarters, updated);
        }

        private static List<String> names(List<CompanyTab> tabs) {
            return tabs.stream().map(CompanyTab::name).toList();
        }
    }

    record NoSettings() implements PanelSettings {
        public static final NoSettings INSTANCE = new NoSettings();
    }

    static PanelSettings defaultsFor(PanelKind kind) {
        return switch (kind) {
            case CHART -> ChartSettings.defaults();
            case NEWS -> new NewsSettings(StoryFilter.Scope.THIS);
            case TIME_AND_SALES -> TimeAndSalesSettings.defaults();
            case WATCHLIST -> WatchlistSettings.defaults();
            case COMPANY, ANALYSTS, FUNDAMENTAL_CHART -> new CompanySettings(CompanyTab.of(kind).orElse(null));
            default -> NoSettings.INSTANCE;
        };
    }
}
