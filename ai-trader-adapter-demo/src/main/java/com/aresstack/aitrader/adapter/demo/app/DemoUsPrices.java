package com.aresstack.aitrader.adapter.demo.app;

import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The daily prices of the invented American market since 2015. The price of a day depends on the share and the date
 * alone, never on "today": what was stored yesterday is still right tomorrow, and ten years of bars can be collected
 * bit by bit like real ones.
 *
 * <p>A course is put together from what moves real shares: the whole market with a slump every third year, the sectors
 * taking turns, a slow rise and fall of each share, its own unrest, and events. Every trading day at least one share
 * falls sharply on heavy volume and recovers over the following weeks or does not, every other day a slide of nine
 * days begins, and every share reports its quarterly figures once a quarter. A search for fallen, oversold or busy
 * shares therefore finds something on every day the demo is started. On the day a share trades without its dividend it
 * is cheaper by that much.
 */
final class DemoUsPrices {
    static final ZoneId ZONE = ZoneId.of("America/New_York");
    static final LocalTime OPEN = LocalTime.of(9, 30), CLOSE = LocalTime.of(16, 0);
    static final LocalDate START = LocalDate.of(2015, 1, 2);
    /** The day on which every share stands at the price its company was given. */
    static final LocalDate REFERENCE = LocalDate.of(2026, 12, 30);
    /** Trading days between two quarterly reports of a share. */
    static final int QUARTER = 63;

    private static final int NOISE = 1, GAP = 2, UPPER = 3, LOWER = 4, VOLUME = 5, PICK = 6, SIZE = 7, FADE = 8, SHAPE = 9;
    private static final int SLIDE_DAYS = 9;
    /** A share that has just fallen is left alone for so many trading days. */
    private static final int REST = 26;
    /** Trading days in which most of a dividend is back in the price. */
    private static final int EARNED_AGAIN = 40;

    private static volatile DemoUsPrices current;

    private final LocalDate[] days;
    /** Logarithm of the closing price by share and trading day. */
    private final double[][] closes;
    /** The part of a day's move that an event caused, by share and trading day; most are 0. */
    private final float[][] shocks;

    private DemoUsPrices(LocalDate until) {
        days = tradingDays(START, until);
        List<DemoUsCompanies.Share> shares = DemoUsCompanies.shares();
        closes = new double[shares.size()][];
        shocks = new float[shares.size()][days.length];
        build(shares);
    }

    /** The prices up to at least the given day. */
    static DemoUsPrices until(LocalDate day) {
        DemoUsPrices prices = current;
        if (prices != null && !prices.last().isBefore(day)) return prices;
        synchronized (DemoUsPrices.class) {
            if (current == null || current.last().isBefore(day)) {
                current = new DemoUsPrices((day.isBefore(REFERENCE) ? REFERENCE : day).plusDays(200));
            }
            return current;
        }
    }

    private LocalDate last() {
        return days[days.length - 1];
    }

    /** Position of the first trading day on or after {@code day}. */
    private int from(LocalDate day) {
        int found = Arrays.binarySearch(days, day);
        return found >= 0 ? found : -found - 1;
    }

    static boolean tradingDay(LocalDate day) {
        return VenueCalendars.newYork().tradingDay(day);
    }

    private static LocalDate[] tradingDays(LocalDate from, LocalDate until) {
        List<LocalDate> days = new ArrayList<>();
        for (LocalDate day = from; !day.isAfter(until); day = day.plusDays(1)) if (tradingDay(day)) days.add(day);
        return days.toArray(LocalDate[]::new);
    }

    // ── Reading ─────────────────────────────────────────────────

    /** The course of one share as the demo market reads it. */
    static DemoMarket.Course course(DemoUsCompanies.Share share) {
        int index = DemoUsCompanies.shares().indexOf(share);
        return new DemoMarket.Course() {
            @Override public List<Day> days(LocalDate from, LocalDate to) {
                return until(to).days(index, share, from, to);
            }

            @Override public ZoneId zone() {
                return ZONE;
            }

            @Override public LocalTime open() {
                return OPEN;
            }

            @Override public LocalTime close() {
                return CLOSE;
            }
        };
    }

    private List<DemoMarket.Course.Day> days(int index, DemoUsCompanies.Share share, LocalDate from, LocalDate to) {
        List<DemoMarket.Course.Day> result = new ArrayList<>();
        long seed = seed(share);
        for (int t = Math.max(1, from(from)); t < days.length && !days[t].isAfter(to); t++) result.add(day(index, share, seed, t));
        return result;
    }

    private DemoMarket.Course.Day day(int index, DemoUsCompanies.Share share, long seed, int t) {
        double before = closes[index][t - 1];
        double close = closes[index][t];
        double shock = shocks[index][t];
        double unrest = share.volatility();
        // News arrive between two sessions, so most of their effect shows in the opening price.
        double open = before + 0.8 * shock + 0.3 * (close - before - shock) + 0.15 * unrest * gauss(seed, t, GAP);
        double high = Math.max(open, close) + 0.5 * unrest * Math.abs(gauss(seed, t, UPPER));
        double low = Math.min(open, close) - 0.5 * unrest * Math.abs(gauss(seed, t, LOWER));
        double event = Math.abs(shock) > 0.025 ? 2.2 + 2.4 * unit(seed, t, VOLUME) : Math.abs(shocks[index][t - 1]) > 0.025 ? 1.5 : 1;
        double turnover = (0.0035 + 25 * unrest * unrest) * StrictMath.exp(0.2 * gauss(seed, t, VOLUME + 20))
                * (1 + 9 * Math.abs(close - before)) * event;
        long volume = Math.round(share.company().shares() * 10_000d * turnover) * 100;
        return new DemoMarket.Course.Day(days[t], StrictMath.exp(open), StrictMath.exp(high), StrictMath.exp(low), StrictMath.exp(close), volume);
    }

    /** What all pieces of these shares were worth together at the last close on or before a day, in millions. */
    static double worth(List<DemoUsCompanies.Share> shares, LocalDate day) {
        DemoUsPrices prices = until(day);
        int found = Arrays.binarySearch(prices.days, day);
        int t = Math.max(0, found >= 0 ? found : -found - 2);
        double sum = 0;
        for (DemoUsCompanies.Share share : shares) sum += share.company().shares() * StrictMath.exp(prices.closes[DemoUsCompanies.shares().indexOf(share)][t]);
        return sum;
    }

    // ── Quarterly reports ───────────────────────────────────────

    /** The days on which a share reacts to its quarterly report, within the given days. */
    static List<LocalDate> reports(DemoUsCompanies.Share share, LocalDate from, LocalDate to) {
        DemoUsPrices prices = until(to);
        int index = DemoUsCompanies.shares().indexOf(share);
        List<LocalDate> reports = new ArrayList<>();
        for (int t = prices.from(from); t < prices.days.length && !prices.days[t].isAfter(to); t++) {
            if (reports(index, t)) reports.add(prices.days[t]);
        }
        return reports;
    }

    private static boolean reports(int index, int t) {
        return Math.floorMod(t + 23 * index, QUARTER) == 0;
    }

    /** How far the price moved on the report of that day, as a fraction. */
    static double reaction(DemoUsCompanies.Share share, LocalDate day) {
        DemoUsPrices prices = until(day);
        int t = prices.from(day);
        int index = DemoUsCompanies.shares().indexOf(share);
        return t < 1 || t >= prices.days.length ? 0 : StrictMath.exp(prices.closes[index][t] - prices.closes[index][t - 1]) - 1;
    }

    // ── The model ───────────────────────────────────────────────

    private void build(List<DemoUsCompanies.Share> shares) {
        int count = days.length;
        int reference = from(REFERENCE);
        double[] market = market(count, reference);
        List<String> sectors = DemoUsCompanies.sectors();
        double[][] rotation = new double[sectors.size()][];
        for (int s = 0; s < rotation.length; s++) rotation[s] = sector(s, rotation.length, count);
        double[][] events = events(shares, count);
        for (int i = 0; i < shares.size(); i++) {
            DemoUsCompanies.Share share = shares.get(i);
            long seed = seed(share);
            double period = 330 + 290 * unit(seed, 0, SHAPE);
            double phase = i / (double) shares.size() + 0.05 * unit(seed, 1, SHAPE);
            double swing = (0.09 + 0.13 * unit(seed, 2, SHAPE)) * (0.7 + 25 * share.volatility());
            double drift = -0.00006 + 0.00034 * unit(seed, 3, SHAPE);
            double[] own = rotation[sectors.indexOf(share.company().sector())];
            double[] close = new double[count];
            double unrest = 0;
            for (int t = 0; t < count; t++) {
                unrest = 0.994 * unrest + 0.62 * share.volatility() * gauss(seed, t, NOISE);
                close[t] = share.beta() * market[t] + own[t] + swing * wave(t / period + phase) + drift * t + unrest + events[i][t];
            }
            anchor(share, close, reference);
            if (share.yield() > 0) {
                payOut(share, i, close);
                anchor(share, close, reference);
            }
            closes[i] = close;
        }
    }

    private static void anchor(DemoUsCompanies.Share share, double[] close, int reference) {
        double shift = StrictMath.log(Double.parseDouble(share.company().open())) - close[reference];
        for (int t = 0; t < close.length; t++) close[t] += shift;
    }

    /** What a share pays out is missing in its price from that day on; over the following weeks it is earned again. */
    private void payOut(DemoUsCompanies.Share share, int index, double[] close) {
        double[] before = close.clone();
        for (LocalDate day : DemoEventCalendar.exDays(index, days[1], last())) {
            int at = from(day);
            double part = StrictMath.log(1 - share.dividend(day.getYear()).doubleValue() / 4 / StrictMath.exp(before[at - 1]));
            shocks[index][at] += (float) part;
            for (int k = 0; at + k < close.length && k < 5 * EARNED_AGAIN; k++) close[at + k] += part * StrictMath.exp(-k / (double) EARNED_AGAIN);
        }
    }

    /** The whole market: a steady rise, every third year a slump of eleven weeks and its recovery. */
    private static double[] market(int count, int reference) {
        double[] level = new double[count];
        double course = 0, unrest = 0;
        for (int t = 0; t < count; t++) {
            int phase = Math.floorMod(t - reference + 330, 780);
            course += phase >= 640 && phase < 695 ? -0.0040 : phase >= 695 ? 0.0024 : 0.00044;
            unrest = 0.985 * unrest + 0.0062 * gauss(0x4D41524B4554L, t, NOISE);
            level[t] = course + unrest;
        }
        return level;
    }

    /** A sector against the market: ahead for some months, then behind, with a little unrest of its own. */
    private static double[] sector(int sector, int sectors, int count) {
        long seed = 0x5345431L * (sector + 7);
        double period = 170 + 150 * unit(seed, 0, SHAPE);
        double phase = sector / (double) sectors;
        double[] level = new double[count];
        double unrest = 0;
        for (int t = 0; t < count; t++) {
            unrest = 0.99 * unrest + 0.0026 * gauss(seed, t, NOISE);
            level[t] = 0.055 * StrictMath.sin(2 * Math.PI * (t / period + phase)) + unrest;
        }
        return level;
    }

    /** One slow rise and fall, from -1 to 1 and back; the rise takes the longer part. */
    private static double wave(double turns) {
        double x = turns - Math.floor(turns);
        return x < 0.62 ? -StrictMath.cos(Math.PI * x / 0.62) : StrictMath.cos(Math.PI * (x - 0.62) / 0.38);
    }

    /** What single events add to the logarithm of each price: sharp falls, slides and quarterly reports, all fading out. */
    private double[][] events(List<DemoUsCompanies.Share> shares, int count) {
        double[][] sum = new double[shares.size()][count];
        int[] busyUntil = new int[shares.size()];
        long seed = 0x4556454E54L;
        for (int t = 0; t < count; t++) {
            for (int i = 0; i < shares.size(); i++) {
                if (!reports(i, t)) continue;
                double jump = 0.45 * shares.get(i).volatility() / 0.012 * 0.085 * gauss(seed(shares.get(i)), t, SIZE);
                jump = Math.max(-0.14, Math.min(0.14, jump));
                jump += Math.signum(jump) * 0.012;
                strike(sum, i, t, jump, 60);
            }
            int falls = unit(seed, t, PICK + 40) < 0.65 ? 2 : 1;
            for (int n = 0; n < falls; n++) {
                int i = pick(seed, t, PICK + n * 10, busyUntil, shares.size());
                busyUntil[i] = t + REST;
                double size = 0.058 + 0.042 * unit(seed, t, SIZE + n * 10);
                // One in five does not recover for a long time: the falling knife among the setbacks.
                double fade = unit(seed, t, FADE + n * 10) < 0.2 ? 150 : 14 + 26 * unit(seed, t, FADE + 1 + n * 10);
                strike(sum, i, t, -size, fade);
            }
            if (t % 2 == 0) {
                int i = pick(seed, t, PICK + 30, busyUntil, shares.size());
                busyUntil[i] = t + REST;
                double depth = 0.09 + 0.06 * unit(seed, t, SIZE + 30);
                double fade = 16 + 26 * unit(seed, t, FADE + 30);
                for (int k = 0; t + k < count && k < 220; k++) {
                    sum[i][t + k] -= depth * (k < SLIDE_DAYS ? (k + 1) / (double) SLIDE_DAYS : StrictMath.exp(-(k - SLIDE_DAYS + 1) / fade));
                }
            }
        }
        return sum;
    }

    private void strike(double[][] sum, int share, int at, double size, double fade) {
        shocks[share][at] += (float) size;
        for (int k = 0; at + k < sum[share].length && k < 5 * fade; k++) sum[share][at + k] += size * StrictMath.exp(-k / fade);
    }

    /** A share that has had some peace; the same for the same day, whatever is asked for later. */
    private static int pick(long seed, int t, int salt, int[] busyUntil, int count) {
        int start = (int) (unit(seed, t, salt) * count);
        for (int step = 0; step < count; step++) {
            int candidate = Math.floorMod(start + step * 7, count);
            if (busyUntil[candidate] <= t) return candidate;
        }
        return start;
    }

    // ── Repeatable chance ───────────────────────────────────────

    private static long seed(DemoUsCompanies.Share share) {
        return share.company().instrument().symbol().hashCode() * 0x9E3779B97F4A7C15L;
    }

    private static double unit(long seed, long index, int salt) {
        long z = seed + 0x9E3779B97F4A7C15L * (index * 64 + salt + 1);
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return ((z ^ (z >>> 31)) >>> 11) * 0x1.0p-53;
    }

    private static double gauss(long seed, long index, int salt) {
        double u = 1 - unit(seed, index, salt), v = unit(seed ^ 0x6A09E667F3BCC909L, index, salt);
        return StrictMath.sqrt(-2 * StrictMath.log(u)) * StrictMath.cos(2 * Math.PI * v);
    }
}
