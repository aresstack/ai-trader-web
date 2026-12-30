package com.aresstack.aitrader.application.research.history;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Works share splits into daily bars whose source has not. When one share becomes four, the price falls to a quarter
 * overnight although nobody has lost anything. The days before are then given in today's shares: prices divided by four,
 * volumes multiplied by four.
 *
 * <p>Where only the bars tell a split from a crash, a day has to look like one in every respect: the price opens and
 * closes where a round ratio puts it, the day is quiet, and no more is traded than the new number of shares explains. A
 * company whose price really falls to a half is traded wildly and many times as much. Ratios below two for one are left
 * alone, because an ordinary crash reaches them. The running day is never judged by its bars: its first minutes are always
 * quiet. A second statement of the close before settles both at once ({@link #between}).
 */
public final class SplitRepair {
    /**
     * A split of shares.
     *
     * @param day       the first day in new shares
     * @param newShares e.g. 4 for four new shares in place of one old
     * @param oldShares e.g. 10 for one new share in place of ten old ones
     */
    public record Split(LocalDate day, int newShares, int oldShares) {
        /** "4 : 1", "1 : 10". */
        public String ratio() {
            return newShares + " : " + oldShares;
        }

        private double factor() {
            return (double) newShares / oldShares;
        }
    }

    /**
     * @param bars   the bars with every split worked in; the given list itself without any
     * @param splits what was found, the oldest first
     */
    public record Result(List<DailyBar> bars, List<Split> splits) {
        /** With one more split, which the bars alone did not tell. */
        Result with(Split split) {
            List<DailyBar> repaired = new ArrayList<>(bars);
            repaired.replaceAll(bar -> bar.session().isBefore(split.day()) ? inNewShares(bar, split.newShares(), split.oldShares()) : bar);
            List<Split> all = new ArrayList<>(splits);
            all.add(split);
            return new Result(repaired, List.copyOf(all));
        }
    }

    private static final int[] RATIOS = {2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 15, 20, 25, 30, 40, 50};
    /** How far opening and close may lie from the exact price after a split. */
    private static final double OPENING = 0.05, CLOSE = 0.09;
    /** Largest range of the day as a share of its price. */
    private static final double QUIET = 0.1;
    /** Volume against the usual one in new shares that is still no rush. */
    private static final double RUSH = 2.5;
    private static final int USUAL_DAYS = 20;
    /** Without volumes only ratios that hardly any crash and no takeover reaches. */
    private static final int SURE_SPLIT = 3, SURE_MERGER = 5;
    /** Below it a single step of the price is a jump. */
    private static final double SMALLEST_PRICE = 1;
    /** The price stays where the split has put it; a single wrong day of the source does not. */
    private static final double STAYS = 0.4;
    private static final int STAYING_DAYS = 3;
    /** Two statements of one close differ by the ratio itself, apart from rounding. */
    private static final double EXACT = 0.01;
    /** From this gap overnight on, a day may be the first one in new shares. */
    private static final double GAP = 1.4;

    private SplitRepair() {
    }

    /**
     * Finds the splits by the bars alone.
     *
     * @param bars     oldest first, one per trading day
     * @param finished the newest trading day that is over; later ones are not judged
     */
    public static Result of(List<DailyBar> bars, LocalDate finished) {
        LinkedList<Split> splits = new LinkedList<>();
        List<DailyBar> repaired = null;
        long newShares = 1, oldShares = 1;
        for (int i = bars.size() - 1; i > 0; i--) {
            Split split = bars.get(i).session().isAfter(finished) ? null : at(bars, i);
            if (split != null) {
                if (repaired == null) repaired = new ArrayList<>(bars);
                splits.addFirst(split);
                newShares *= split.newShares();
                oldShares *= split.oldShares();
            }
            if (repaired != null) repaired.set(i - 1, inNewShares(bars.get(i - 1), newShares, oldShares));
        }
        return new Result(repaired == null ? bars : repaired, List.copyOf(splits));
    }

    /** Whether the price has jumped so far overnight that a split may be behind it. */
    static boolean jumped(DailyBar before, DailyBar day) {
        double close = before.close().doubleValue(), first = day.open().doubleValue();
        return close > 0 && first > 0 && Math.max(close / first, first / close) >= GAP;
    }

    /**
     * The split behind two statements of the same close, one in old shares and one in new ones; empty when none explains
     * the difference.
     *
     * @param day the first day in new shares
     */
    static Optional<Split> between(LocalDate day, BigDecimal inOldShares, BigDecimal inNewShares) {
        double factor = inOldShares.doubleValue() / inNewShares.doubleValue();
        if (!(factor > 0) || Double.isInfinite(factor)) return Optional.empty();
        if (fits(factor, 1.5, EXACT)) return Optional.of(new Split(day, 3, 2));
        int ratio = closest(Math.max(factor, 1 / factor));
        if (!fits(Math.max(factor, 1 / factor), ratio, EXACT)) return Optional.empty();
        return Optional.of(factor > 1 ? new Split(day, ratio, 1) : new Split(day, 1, ratio));
    }

    /**
     * The days a source has just stated again, in the shares of the stored ones. For a while after a split it may go on
     * stating the days before it in old shares: then those differ from the stored ones by the ratio, and the days since do not.
     *
     * @param stored what is kept, oldest first
     * @param fresh  the newest days, oldest first
     */
    static List<DailyBar> again(List<DailyBar> stored, List<DailyBar> fresh) {
        Map<LocalDate, BigDecimal> closes = new HashMap<>();
        for (DailyBar bar : stored.subList(Math.max(0, stored.size() - fresh.size() - USUAL_DAYS), stored.size())) closes.put(bar.session(), bar.close());
        boolean agreed = false;
        for (int i = fresh.size() - 1; i >= 0; i--) {
            BigDecimal close = closes.get(fresh.get(i).session());
            if (close == null || close.signum() <= 0) continue;
            if (Math.abs(fresh.get(i).close().doubleValue() / close.doubleValue() - 1) <= STAYS) {
                agreed = true;
                continue;
            }
            // Without a day on which both agree the source has worked in the split by itself, or the prices are of something else.
            Optional<Split> split = agreed ? between(fresh.get(i + 1).session(), fresh.get(i).close(), close) : Optional.empty();
            return split.map(found -> new Result(fresh, List.of()).with(found).bars()).orElse(fresh);
        }
        return fresh;
    }

    private static Split at(List<DailyBar> bars, int index) {
        DailyBar day = bars.get(index);
        if (!jumped(bars.get(index - 1), day)) return null;
        double before = bars.get(index - 1).close().doubleValue();
        double first = day.open().doubleValue(), last = day.close().doubleValue();
        if (!(last > 0) || Math.max(before, last) < SMALLEST_PRICE) return null;
        if ((day.high().doubleValue() - day.low().doubleValue()) / last > QUIET || !stays(bars, index, last)) return null;
        boolean divided = first < before;
        double opening = divided ? before / first : first / before;
        int ratio = closest(opening);
        if (!fits(opening, ratio, OPENING) || !fits(divided ? before / last : last / before, ratio, CLOSE)) return null;
        Split split = divided ? new Split(day.session(), ratio, 1) : new Split(day.session(), 1, ratio);
        double usual = usualVolume(bars, index);
        double volume = day.volume() == null ? 0 : day.volume().doubleValue();
        boolean calm = usual > 0 && volume > 0 ? volume <= usual * split.factor() * RUSH : ratio >= (divided ? SURE_SPLIT : SURE_MERGER);
        return calm ? split : null;
    }

    private static int closest(double value) {
        int best = RATIOS[0];
        for (int ratio : RATIOS) if (Math.abs(value / ratio - 1) < Math.abs(value / best - 1)) best = ratio;
        return best;
    }

    private static boolean fits(double value, double ratio, double tolerance) {
        return Math.abs(value / ratio - 1) <= tolerance;
    }

    private static boolean stays(List<DailyBar> bars, int index, double price) {
        for (int i = index + 1; i < bars.size() && i <= index + STAYING_DAYS; i++) {
            if (Math.abs(bars.get(i).close().doubleValue() / price - 1) > STAYS) return false;
        }
        return true;
    }

    /** Average volume of the days before; 0 when too few of them have one. */
    private static double usualVolume(List<DailyBar> bars, int index) {
        double sum = 0;
        int count = 0;
        for (int i = Math.max(0, index - USUAL_DAYS); i < index; i++) {
            BigDecimal volume = bars.get(i).volume();
            if (volume == null || volume.signum() <= 0) continue;
            sum += volume.doubleValue();
            count++;
        }
        return count < USUAL_DAYS / 2 ? 0 : sum / count;
    }

    private static DailyBar inNewShares(DailyBar bar, long newShares, long oldShares) {
        BigDecimal more = BigDecimal.valueOf(newShares), fewer = BigDecimal.valueOf(oldShares);
        return new DailyBar(bar.session(), scaled(bar.open(), fewer, more, 6), scaled(bar.high(), fewer, more, 6), scaled(bar.low(), fewer, more, 6),
                scaled(bar.close(), fewer, more, 6), bar.volume() == null ? null : scaled(bar.volume(), more, fewer, 0));
    }

    private static BigDecimal scaled(BigDecimal value, BigDecimal times, BigDecimal through, int digits) {
        BigDecimal result = value.multiply(times).divide(through, digits, RoundingMode.HALF_EVEN).stripTrailingZeros();
        return result.scale() < 0 ? result.setScale(0) : result;
    }
}
