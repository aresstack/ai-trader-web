package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * The finished trading days of one share as plain arrays, oldest first, ready to be measured on.
 *
 * <p>What would look like a signal or a loss without being one is taken out first:
 * <ul>
 * <li>the running day and days without a complete set of prices or without any trade,
 * <li>single prices that are plainly wrong because the next day is back where it was,
 * <li>splits the source has not worked into its older prices,
 * <li>known dividends: on the day after which the dividend no longer comes with the share, the price
 *     falls by its amount although the owner has lost nothing.
 * </ul>
 * Prices before such a day are scaled, as it is usual for adjusted closing prices, so moves in percent
 * stay right on both sides of it.
 */
public final class PriceHistory {
    /**
     * A dividend per share.
     *
     * @param day   the first day on which the share trades without the dividend, or the day it is paid
     * @param exact true for the former. Many sources name the day of payment, which follows a few days
     *              later; then the day before it is taken on which the price opened lower by about as much
     */
    public record Dividend(LocalDate day, double amount, boolean exact) {
    }

    /** Trading days between the first day without the dividend and its payment, at most. */
    private static final int PAYMENT_DAYS = 4;

    /** New shares per old one of the splits that are looked for; smaller ones cannot be told from a loss. */
    private static final double[] SPLITS = {2, 3, 4, 5, 6, 7, 8, 10, 12, 15, 20, 25, 30, 40, 50, 100};
    private static final double SPLIT_TOLERANCE = 0.05;
    /** A price that is this many times the ones around it is a mistake of the source. */
    private static final double SPIKE = 2.5;

    private final String isin;
    private final String name;
    private final Situation.Market market;
    private final int[] days;
    private final double[] open;
    private final double[] high;
    private final double[] low;
    private final double[] close;
    private final double[] volume;
    private final long stamp;
    private final int splits;
    private List<Candle> candles;

    private PriceHistory(String isin, String name, Situation.Market market, int[] days, double[] open, double[] high, double[] low,
                         double[] close, double[] volume, long stamp, int splits) {
        this.isin = Objects.requireNonNull(isin, "isin");
        this.name = name == null || name.isBlank() ? isin : name;
        this.market = Objects.requireNonNull(market, "market");
        this.days = days;
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
        this.volume = volume;
        this.stamp = stamp;
        this.splits = splits;
    }

    /**
     * @param bars      daily bars, oldest first
     * @param today     the running day at the home market; it and anything later is left out
     * @param dividends what is known of the share's dividends; may be empty
     */
    public static PriceHistory of(String isin, String name, Situation.Market market, List<DailyBar> bars, LocalDate today,
                                  List<Dividend> dividends) {
        int n = 0;
        int[] days = new int[bars.size()];
        double[] open = new double[bars.size()];
        double[] high = new double[bars.size()];
        double[] low = new double[bars.size()];
        double[] close = new double[bars.size()];
        double[] volume = new double[bars.size()];
        for (DailyBar bar : bars) {
            if (!bar.session().isBefore(today)) break;
            double o = number(bar.open()), h = number(bar.high()), l = number(bar.low()), c = number(bar.close()), v = number(bar.volume());
            if (!(o > 0 && h > 0 && l > 0 && c > 0)) continue;
            // A day nobody traded on is listed by some sources with the old price four times.
            if (v == 0 && o == c && h == l && n > 0 && c == close[n - 1]) continue;
            int day = (int) bar.session().toEpochDay();
            if (n > 0 && day <= days[n - 1]) continue;
            days[n] = day;
            open[n] = o;
            // Rounding at the source can leave the high a trace below the close.
            high[n] = Math.max(h, Math.max(o, c));
            low[n] = Math.min(l, Math.min(o, c));
            close[n] = c;
            volume[n] = v;
            n++;
        }
        n = withoutSpikes(n, days, open, high, low, close, volume);
        long stamp = stamp(n, days, open, high, low, close, dividends);
        days = Arrays.copyOf(days, n);
        open = Arrays.copyOf(open, n);
        high = Arrays.copyOf(high, n);
        low = Arrays.copyOf(low, n);
        close = Arrays.copyOf(close, n);
        volume = Arrays.copyOf(volume, n);
        int splits = adjust(days, open, high, low, close, volume, lost(days, open, close, dividends));
        return new PriceHistory(isin, name, market, days, open, high, low, close, volume, stamp, splits);
    }

    private static double number(BigDecimal value) {
        return value == null ? Double.NaN : value.doubleValue();
    }

    /** Drops single days whose close is far from both neighbours while these are close to each other. */
    private static int withoutSpikes(int n, int[] days, double[] open, double[] high, double[] low, double[] close, double[] volume) {
        int kept = 0;
        for (int i = 0; i < n; i++) {
            if (kept > 0 && i + 1 < n) {
                double before = close[kept - 1], after = close[i + 1];
                boolean calm = Math.max(before, after) / Math.min(before, after) < 1.3;
                double off = Math.max(close[i] / before, before / close[i]);
                if (calm && off > SPIKE) continue;
            }
            days[kept] = days[i];
            open[kept] = open[i];
            high[kept] = high[i];
            low[kept] = low[i];
            close[kept] = close[i];
            volume[kept] = volume[i];
            kept++;
        }
        return kept;
    }

    /** Per trading day the dividend the share no longer carries from then on. */
    private static double[] lost(int[] days, double[] open, double[] close, List<Dividend> dividends) {
        double[] lost = new double[days.length];
        for (Dividend dividend : dividends) {
            int day = Arrays.binarySearch(days, (int) dividend.day().toEpochDay());
            if (day < 0) day = -day - 1;
            if (day == 0 || day >= days.length || !(dividend.amount() > 0)) continue;
            if (!dividend.exact()) day = firstWithout(day, dividend.amount(), open, close);
            if (day > 0 && dividend.amount() < 0.25 * close[day - 1]) lost[day] += dividend.amount();
        }
        return lost;
    }

    /** The day up to {@code paid} that opened lower by an amount closest to the dividend; -1 when none did. */
    private static int firstWithout(int paid, double amount, double[] open, double[] close) {
        int best = -1;
        double closest = 0.6 * amount;
        for (int day = paid; day > 0 && day >= paid - PAYMENT_DAYS; day--) {
            double off = Math.abs(close[day - 1] - open[day] - amount);
            if (off >= closest) continue;
            closest = off;
            best = day;
        }
        return best;
    }

    /** Scales the prices before each split and each known dividend; returns the number of splits found. */
    private static int adjust(int[] days, double[] open, double[] high, double[] low, double[] close, double[] volume, double[] lost) {
        int splits = 0;
        double factor = 1;
        double volumeFactor = 1;
        for (int i = days.length - 1; i >= 0; i--) {
            // The raw prices of day i + 1 are no longer needed here; day i is still as the source gave it.
            if (i + 1 < days.length) {
                double split = splitAt(i + 1, open, high, low, close, volume, factor, volumeFactor);
                if (split != 1) {
                    splits++;
                    factor /= split;
                    volumeFactor *= split;
                } else {
                    factor *= 1 - lost[i + 1] / close[i];
                }
            }
            open[i] *= factor;
            high[i] *= factor;
            low[i] *= factor;
            close[i] *= factor;
            volume[i] *= volumeFactor;
        }
        return splits;
    }

    /**
     * New shares per old one when day {@code i} looks like the first day after a split the older prices
     * do not know, below 1 for shares put together, 1 for none. A split moves the price by a round
     * factor overnight, the day itself is calm and the number of traded shares changes by about the same
     * factor; a crash moves it by any factor, on a wild day and with many times the usual trade.
     *
     * <p>Day {@code i} is already scaled by {@code factor}, the days before are not.
     */
    private static double splitAt(int i, double[] open, double[] high, double[] low, double[] close, double[] volume, double factor,
                                  double volumeFactor) {
        double after = open[i] / factor;
        double before = close[i - 1];
        double ratio = before / after;
        double size = Math.max(ratio, 1 / ratio);
        if (size < SPLITS[0] * (1 - SPLIT_TOLERANCE)) return 1;
        for (double candidate : SPLITS) {
            if (Math.abs(size / candidate - 1) > SPLIT_TOLERANCE) continue;
            double split = ratio > 1 ? candidate : 1 / candidate;
            if ((high[i] - low[i]) / open[i] > 0.2) return 1;
            double usual = usualVolume(volume, i);
            double now = volume[i] / volumeFactor;
            if (usual > 0 && now > 0 && now / (usual * split) > 5) return 1;
            return split;
        }
        return 1;
    }

    private static double usualVolume(double[] volume, int before) {
        double[] recent = Arrays.stream(volume, Math.max(0, before - 20), before).filter(value -> value > 0).sorted().toArray();
        return recent.length < 5 ? Double.NaN : recent[recent.length / 2];
    }

    private static long stamp(int n, int[] days, double[] open, double[] high, double[] low, double[] close, List<Dividend> dividends) {
        long hash = 1125899906842597L + n;
        for (int i = 0; i < n; i++) {
            hash = 31 * hash + days[i];
            hash = 31 * hash + Double.doubleToLongBits(open[i]);
            hash = 31 * hash + Double.doubleToLongBits(high[i]);
            hash = 31 * hash + Double.doubleToLongBits(low[i]);
            hash = 31 * hash + Double.doubleToLongBits(close[i]);
        }
        for (Dividend dividend : dividends) {
            hash = 31 * hash + dividend.day().toEpochDay();
            hash = 31 * hash + Double.doubleToLongBits(dividend.amount());
        }
        return hash;
    }

    /** The finished days as candles, for the parts of the application that work on these; built once. */
    public synchronized List<Candle> candles() {
        if (candles == null) {
            List<Candle> built = new ArrayList<>(days.length);
            for (int i = 0; i < days.length; i++) {
                built.add(new Candle(Instant.ofEpochSecond(days[i] * 86_400L), BigDecimal.valueOf(open[i]), BigDecimal.valueOf(high[i]),
                        BigDecimal.valueOf(low[i]), BigDecimal.valueOf(close[i]),
                        Double.isNaN(volume[i]) ? BigDecimal.ZERO : BigDecimal.valueOf(volume[i])));
            }
            candles = List.copyOf(built);
        }
        return candles;
    }

    public String isin() {
        return isin;
    }

    public String name() {
        return name;
    }

    public Situation.Market market() {
        return market;
    }

    public int size() {
        return days.length;
    }

    /** The trading day as days since 1970-01-01. */
    public int day(int index) {
        return days[index];
    }

    public double open(int index) {
        return open[index];
    }

    public double high(int index) {
        return high[index];
    }

    public double low(int index) {
        return low[index];
    }

    public double close(int index) {
        return close[index];
    }

    /** Traded shares; NaN where the source does not say. */
    public double volume(int index) {
        return volume[index];
    }

    double[] opens() {
        return open;
    }

    double[] highs() {
        return high;
    }

    double[] lows() {
        return low;
    }

    double[] closes() {
        return close;
    }

    int[] days() {
        return days;
    }

    /** Fingerprint of the prices as the source gave them and of the known dividends. */
    public long stamp() {
        return stamp;
    }

    /** How many splits were found that the source had not worked into its older prices. */
    public int splits() {
        return splits;
    }
}
