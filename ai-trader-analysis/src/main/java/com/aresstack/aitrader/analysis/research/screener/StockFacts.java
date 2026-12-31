package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorLine;
import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.indicator.Ta4jIndicatorEngine;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRegistry;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSeries;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.application.research.sectors.StockSectors.Classified;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.research.screener.StockFigures;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Everything the screener, the sectors and the market map know about one share: its last trading days, its sector and
 * its company's figures. Indicators and patterns are computed when somebody asks and kept, so ten searches over the
 * same market compute each of them once.
 *
 * <p>{@code back} counts trading days: 0 is the newest one, 1 the one before. A search asked for {@code back = 1} answers
 * what it would have answered a trading day earlier, which is how "new since yesterday" is known.
 *
 * <p>Unknown numbers are {@code NaN}, never zero. Safe for several threads.
 */
public final class StockFacts {
    public static final int WEEK = 5;
    public static final int MONTH = 21;
    public static final int QUARTER = 63;
    public static final int YEAR = 252;
    /** Below this number of trading days nobody can speak of a year's high or low. */
    private static final int YEAR_MINIMUM = 200;
    private static final int VOLUME_MINIMUM = 40;
    /** Two years are enough for the longest average with a year of it to look back on. */
    public static final int KEPT = 2 * YEAR + QUARTER;
    private static final PatternRegistry PATTERNS = PatternRegistry.standard();

    private final String isin;
    private final String name;
    private final DailySeries series;
    private final Classified classified;
    private final StockFigures figures;
    private final IndicatorEngine engine;
    /** The part of a usual day's volume that is traded by now; 1 when the newest day is over. */
    private final double dayShare;
    private final LocalDate[] days;
    private final double[] open;
    private final double[] high;
    private final double[] low;
    private final double[] close;
    private final double[] volume;
    private final Map<IndicatorSpec, List<IndicatorLine>> indicators = new ConcurrentHashMap<>();
    private volatile Found patterns;

    /** Patterns with the rules they were found with; the user can change those. */
    private record Found(PatternSettings rules, List<PatternMatch> matches) {
    }

    public StockFacts(String isin, String name, DailySeries series, Classified classified, StockFigures figures) {
        this(isin, name, series, classified, figures, 1);
    }

    /**
     * @param series     the share's daily bars; only the newest are kept
     * @param classified its sector, null when nobody knows
     * @param figures    its company's figures, null when nobody knows
     * @param dayShare   the part of a usual day's volume that is traded when the newest bar was read ({@link VolumeCurve});
     *                   1 when that day is over, NaN when it is too early to say
     */
    public StockFacts(String isin, String name, DailySeries series, Classified classified, StockFigures figures, double dayShare) {
        this.engine = new Ta4jIndicatorEngine();
        this.dayShare = dayShare;
        this.isin = isin;
        this.name = name == null || name.isBlank() ? series.name() : name;
        this.classified = classified;
        this.figures = figures;
        List<DailyBar> bars = series.recent(KEPT);
        int count = bars.size();
        days = new LocalDate[count];
        open = new double[count];
        high = new double[count];
        low = new double[count];
        close = new double[count];
        volume = new double[count];
        for (int i = 0; i < count; i++) {
            DailyBar bar = bars.get(i);
            days[i] = bar.session();
            open[i] = bar.open().doubleValue();
            high[i] = bar.high().doubleValue();
            low[i] = bar.low().doubleValue();
            close[i] = bar.close().doubleValue();
            volume[i] = bar.volume() == null || !series.homeListing() ? Double.NaN : bar.volume().doubleValue();
        }
        // The bars are in the arrays now; what stays of the series is the listing and its names.
        this.series = new DailySeries(series.isin(), series.instrumentId(), series.symbol(), series.name(), series.wkn(), series.listing(),
                series.homeListing(), series.since(), List.of(), series.checkedAt());
    }

    /** The same days with other figures, e.g. after a company has reported. */
    public StockFacts with(Classified sector, StockFigures newer) {
        return new StockFacts(this, sector, newer);
    }

    private StockFacts(StockFacts same, Classified classified, StockFigures figures) {
        this.isin = same.isin;
        this.name = same.name;
        this.series = same.series;
        this.classified = classified;
        this.figures = figures;
        this.engine = same.engine;
        this.dayShare = same.dayShare;
        this.days = same.days;
        this.open = same.open;
        this.high = same.high;
        this.low = same.low;
        this.close = same.close;
        this.volume = same.volume;
        this.indicators.putAll(same.indicators);
        this.patterns = same.patterns;
    }

    public String isin() {
        return isin;
    }

    public String name() {
        return name;
    }

    /** The ticker symbol at the home exchange; empty when unknown. */
    public String symbol() {
        return classified != null && !classified.symbol().isEmpty() ? classified.symbol() : series.symbol();
    }

    public String wkn() {
        return series.wkn();
    }

    public String instrumentId() {
        return series.instrumentId();
    }

    /** Where the prices come from. */
    public Listing listing() {
        return series.listing();
    }

    public String currency() {
        return series.listing().currency();
    }

    public Optional<Sector> sector() {
        return Optional.ofNullable(classified).map(Classified::sector);
    }

    /** The part of its sector; empty when unknown. */
    public String industry() {
        return classified == null ? "" : classified.industry();
    }

    public Optional<StockFigures> figures() {
        return Optional.ofNullable(figures);
    }

    /** How many trading days are known. */
    public int size() {
        return days.length;
    }

    /** The newest trading day known; null without any. */
    public LocalDate session() {
        return days.length == 0 ? null : days[days.length - 1];
    }

    /** When the newest prices were read. */
    public Instant readAt() {
        return series.checkedAt();
    }

    /** Whether the newest day was over when it was read, so that its last price is the close. */
    public boolean dayOver() {
        return dayShare >= 1;
    }

    public LocalDate day(int back) {
        int index = days.length - 1 - back;
        return index < 0 || back < 0 ? null : days[index];
    }

    public double open(int back) {
        return at(open, back);
    }

    public double high(int back) {
        return at(high, back);
    }

    public double low(int back) {
        return at(low, back);
    }

    public double close(int back) {
        return at(close, back);
    }

    public double volume(int back) {
        return at(volume, back);
    }

    /** The newest closes, oldest first, for a small line. */
    public double[] closes(int count) {
        int from = Math.max(0, close.length - count);
        return java.util.Arrays.copyOfRange(close, from, close.length);
    }

    private static double at(double[] values, int back) {
        int index = values.length - 1 - back;
        return back < 0 || index < 0 ? Double.NaN : values[index];
    }

    /** Close against the close {@code sessions} trading days earlier, in percent. */
    public double change(int sessions, int back) {
        double base = close(back + sessions);
        return base > 0 ? (close(back) / base - 1) * 100 : Double.NaN;
    }

    /** How far the newest price is below the highest one of the last twelve months, in percent; NaN with too short a history. */
    public double belowYearHigh() {
        return value(Measure.FROM_YEAR_HIGH, 0);
    }

    /** What this share alone can answer; comparisons and dates belong to {@link MarketFacts#value}. */
    double value(Measure measure, int back) {
        return switch (measure) {
            case PRICE -> close(back);
            case CHANGE -> change(1, back);
            case CHANGE_WEEK -> change(WEEK, back);
            case CHANGE_MONTH -> change(MONTH, back);
            case CHANGE_QUARTER -> change(QUARTER, back);
            case CHANGE_YEAR -> change(YEAR, back);
            case GAP -> close(back + 1) > 0 ? (open(back) / close(back + 1) - 1) * 100 : Double.NaN;
            case FROM_HIGH -> {
                double top = Double.NaN;
                for (int i = 0; i < QUARTER && !Double.isNaN(close(back + i)); i++) top = Double.isNaN(top) ? close(back) : Math.max(top, close(back + i));
                yield size() - back < QUARTER ? Double.NaN : (close(back) / top - 1) * 100;
            }
            case FROM_YEAR_HIGH -> against(back, Double.isNaN(yearHigh(back)) ? Double.NaN : high((int) yearHigh(back)));
            case FROM_YEAR_LOW -> against(back, Double.isNaN(yearLow(back)) ? Double.NaN : low((int) yearLow(back)));
            case DAYS_SINCE_YEAR_HIGH -> yearHigh(back) - back;
            case DAYS_SINCE_YEAR_LOW -> yearLow(back) - back;
            case FALLING_DAYS -> run(back, -1);
            case RISING_DAYS -> run(back, 1);
            case DAY_RANGE -> indicator(IndicatorSpec.of(IndicatorType.ATR).with("period", 14), "", back) / close(back) * 100;
            case VOLUME_RATIO -> volume(back) / averageVolume(back) / (back == 0 ? dayShare : 1);
            case TURNOVER -> turnover(back);
            case VOLUME -> volume(back);
            case MARKET_CAP -> figures == null ? Double.NaN : figures.marketCap(close(back)) / 1e9;
            case PE -> figures == null ? Double.NaN : figures.priceEarnings(close(back));
            case PS -> figures == null ? Double.NaN : figures.priceSales(close(back));
            case PB -> figures == null ? Double.NaN : figures.priceBook(close(back));
            case DIVIDEND_YIELD -> figures == null ? Double.NaN : figures.dividendYield(close(back));
            case REVENUE_GROWTH -> figures == null ? Double.NaN : figures.revenueGrowth();
            case PROFIT_GROWTH -> figures == null ? Double.NaN : figures.netIncomeGrowth();
            case MARGIN -> figures == null ? Double.NaN : figures.netMargin();
            case AGAINST_SECTOR, AGAINST_SECTOR_WEEK, AGAINST_SECTOR_MONTH, AGAINST_MARKET, AGAINST_MARKET_MONTH, EARNINGS_IN -> Double.NaN;
        };
    }

    /** How many trading days before the newest one the highest price of the year was paid; NaN with too short a history. */
    double yearHigh(int back) {
        if (size() - back < YEAR_MINIMUM) return Double.NaN;
        int best = back;
        for (int i = back; i < back + YEAR && i < size(); i++) if (high(i) > high(best)) best = i;
        return best;
    }

    double yearLow(int back) {
        if (size() - back < YEAR_MINIMUM) return Double.NaN;
        int best = back;
        for (int i = back; i < back + YEAR && i < size(); i++) if (low(i) < low(best)) best = i;
        return best;
    }

    /** The highest price before the day in question, i.e. what a new high had to pass. */
    double earlierYearHigh(int back) {
        double top = Double.NaN;
        for (int i = back + 1; i < back + 1 + YEAR && i < size(); i++) top = Double.isNaN(top) ? high(i) : Math.max(top, high(i));
        return top;
    }

    private double against(int back, double level) {
        return level > 0 ? (close(back) / level - 1) * 100 : Double.NaN;
    }

    private double run(int back, int direction) {
        if (size() - back < 2) return Double.NaN;
        int days = 0;
        while (Math.signum(close(back + days) - close(back + days + 1)) == direction) days++;
        return days;
    }

    /** Mean of the three months before the day, so an unusual day does not hide in its own average. */
    double averageVolume(int back) {
        double sum = 0;
        int count = 0;
        for (int i = back + 1; i <= back + QUARTER; i++) {
            double one = volume(i);
            if (Double.isNaN(one)) continue;
            sum += one;
            count++;
        }
        // A venue that reports no volume at all delivers zeros; that is "unknown", not "nothing traded".
        return count < VOLUME_MINIMUM || sum == 0 ? Double.NaN : sum / count;
    }

    private double turnover(int back) {
        double sum = 0;
        int count = 0;
        // An unfinished day would only pull the average down.
        int from = back == 0 && dayShare != 1 ? 1 : back;
        for (int i = from; i < from + MONTH; i++) {
            double one = volume(i) * close(i);
            if (Double.isNaN(one)) continue;
            sum += one;
            count++;
        }
        return count < MONTH / 2 || sum == 0 ? Double.NaN : sum / count / 1e6;
    }

    /**
     * An indicator of the chart on daily bars.
     *
     * @param line the key of its line; empty for the first one that has a value that day, because the Supertrend, for
     *             example, runs either below or above the price
     */
    public double indicator(IndicatorSpec spec, String line, int back) {
        int index = days.length - 1 - back;
        if (back < 0 || index < 0) return Double.NaN;
        for (IndicatorLine one : lines(spec)) {
            if (!line.isEmpty() && !one.key().equals(line)) continue;
            double value = one.at(index);
            if (!line.isEmpty() || !Double.isNaN(value)) return value;
        }
        return Double.NaN;
    }

    private List<IndicatorLine> lines(IndicatorSpec spec) {
        List<IndicatorLine> known = indicators.get(spec);
        if (known != null) return known;
        List<IndicatorLine> computed;
        try {
            IndicatorResult result = engine.compute(spec, candles());
            computed = result.lines();
        } catch (RuntimeException impossible) {
            // Too few days for this indicator: unknown, like any other missing number.
            computed = List.of();
        }
        indicators.put(spec, computed);
        return computed;
    }

    /** Chart and candle patterns of the known days; the indexes count from the oldest day. */
    public List<PatternMatch> patterns() {
        PatternSettings rules = PatternRules.inForce();
        Found known = patterns;
        if (known != null && known.rules().equals(rules)) return known.matches();
        List<PatternMatch> found;
        try {
            found = List.copyOf(PATTERNS.detect(PatternSeries.of(candles()), Set.of(PatternKind.values()), rules));
        } catch (RuntimeException impossible) {
            found = List.of();
        }
        patterns = new Found(rules, found);
        return found;
    }

    /** The days as candles, oldest first, for the chart and for whoever computes on candles. */
    public List<Candle> candles() {
        List<Candle> candles = new ArrayList<>(days.length);
        for (int i = 0; i < days.length; i++) {
            candles.add(new Candle(days[i].atTime(12, 0).toInstant(ZoneOffset.UTC), BigDecimal.valueOf(open[i]), BigDecimal.valueOf(high[i]),
                    BigDecimal.valueOf(low[i]), BigDecimal.valueOf(close[i]), Double.isNaN(volume[i]) ? BigDecimal.ZERO : BigDecimal.valueOf(volume[i])));
        }
        return candles;
    }
}
