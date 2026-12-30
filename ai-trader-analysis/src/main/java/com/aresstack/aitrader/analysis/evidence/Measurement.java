package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Compares what the price did after a signal with what comparable shares without it did over the same
 * days. Comparable means: same market, same trend, similar volatility. That way neither the direction
 * of the whole market nor the kind of share the signal prefers is taken for a merit of the signal.
 *
 * <p>How it stays honest:
 * <ul>
 * <li>A signal known at a close is bought at the next open and sold at a later close.
 * <li>Hundreds of shares move together and long holding times overlap, so a thousand cases are far
 *     fewer independent observations. The uncertainty is computed from whole trading days, with the
 *     overlap taken into account, and demands more the fewer separate stretches of time there are.
 * <li>The older two thirds of the prices are for finding a difference, the newest third for checking it.
 *     Only what shows in both is called measurable. Cases that reach across the border count in neither.
 *     Counted are prices and not years: while only some shares have their older years, those years hold
 *     little, and a border in the middle of them would leave nothing to find anything in.
 * <li>Many signals are tried, and some look good by luck. The hurdle for finding is set so that in the
 *     whole table about one false alarm is to be expected; the narrower the situation, the more of them
 *     there are to try and the higher it gets.
 * </ul>
 *
 * <p>Prepared once and then asked by several threads, each with a {@link Workspace} of its own.
 */
final class Measurement {
    /** Trading days after the signal the price is looked at. */
    static final int[] HORIZONS = {1, 5, 10, 20, 60};

    private static final int TRENDS = Situation.Trend.values().length;
    private static final int PHASES = Situation.Phase.values().length;
    private static final int MARKETS = Situation.Market.values().length;
    private static final int SITUATIONS = MARKETS * TRENDS * PHASES;
    /** Calm, usual and restless thirds of a market's shares on a day. */
    private static final int VOLATILITIES = 3;
    private static final int CELLS = MARKETS * TRENDS * VOLATILITIES;
    private static final int VOLATILITY_DAYS = 60;

    /** Shares without the signal that are needed to say what was usual on a day. */
    private static final int COMPARED = 5;
    private static final double FEWEST_STRETCHES = 10;
    /** This many of so many parts of the prices are for finding, the rest is for checking. */
    private static final int FIND_PARTS = 2, PARTS = 3;
    /** Chance of a false find per signal, holding time and direction; the check lets one in twenty of these through. */
    private static final double FIND_CHANCE = 0.005;
    private static final double CHECK_CHANCE = 0.05;

    /** The median is read from counts per tenth of a percent between -100 % and +100 %. */
    private static final int BINS = 2000;
    private static final double BIN = 0.1;

    private final List<ShareSignals> shares;
    private final double costs;
    private final int firstDay;
    private final int[] calendar;
    /** Position of a day in the calendar, by days since {@link #firstDay}. */
    private final int[] position;
    private final int dates;
    /** The first day of a market that checks what the days before it showed. */
    private final int[] border = new int[MARKETS];
    /** Per share and day the group of comparable shares it belongs to. */
    private final byte[][] cells;
    private final byte[][] phases = new byte[MARKETS][];
    private final int[] allCount;
    private final double[] allSum;
    private final double[] allHigher;
    private final double[][] anyDay = new double[SITUATIONS][HORIZONS.length];
    private final int[] securities = new int[MARKETS];
    private final int[] from = new int[MARKETS];
    private final int[] to = new int[MARKETS];

    /**
     * @param costs assumed costs of buying and selling together in percent
     */
    Measurement(List<ShareSignals> shares, double costs) {
        this.shares = List.copyOf(shares);
        this.costs = costs;
        int first = Integer.MAX_VALUE;
        int last = Integer.MIN_VALUE;
        for (ShareSignals share : this.shares) {
            if (share.size() == 0) continue;
            first = Math.min(first, share.days()[0]);
            last = Math.max(last, share.days()[share.size() - 1]);
        }
        if (first > last) throw new IllegalArgumentException("nothing to measure on");
        firstDay = first;
        position = new int[last - first + 1];
        for (ShareSignals share : this.shares) for (int day : share.days()) position[day - firstDay] = 1;
        int count = 0;
        int[] days = new int[position.length];
        for (int i = 0; i < position.length; i++) {
            if (position[i] == 0) {
                position[i] = -1;
                continue;
            }
            days[count] = firstDay + i;
            position[i] = count++;
        }
        calendar = Arrays.copyOf(days, count);
        dates = count;
        Arrays.fill(from, Integer.MAX_VALUE);
        Arrays.fill(to, -1);
        int[][] prices = new int[MARKETS][dates];
        for (ShareSignals share : this.shares) {
            if (share.size() == 0) continue;
            count(0, share, prices[0]);
            if (market(share) != 0) count(market(share), share, prices[market(share)]);
        }
        for (int market = 0; market < MARKETS; market++) border[market] = border(prices[market]);
        for (int market = 0; market < MARKETS; market++) phases[market] = phases(market);
        cells = cells();
        allCount = new int[CELLS * HORIZONS.length * dates];
        allSum = new double[allCount.length];
        allHigher = new double[allCount.length];
        everyDay();
    }

    private void count(int market, ShareSignals share, int[] prices) {
        securities[market]++;
        from[market] = Math.min(from[market], at(share, 0));
        to[market] = Math.max(to[market], at(share, share.size() - 1));
        for (int i = 0; i < share.size(); i++) prices[at(share, i)]++;
    }

    private static int border(int[] prices) {
        long all = Arrays.stream(prices).asLongStream().sum();
        long before = 0;
        int date = 0;
        while (before * PARTS < all * FIND_PARTS) before += prices[date++];
        return date;
    }

    private int at(ShareSignals share, int index) {
        return position[share.days()[index] - firstDay];
    }

    private static int market(ShareSignals share) {
        return Situation.Market.of(share.market()).ordinal();
    }

    static int situation(int market, int trend, int phase) {
        return (market * TRENDS + trend) * PHASES + phase;
    }

    private static Situation situation(int index) {
        return new Situation(Situation.Market.values()[index / (TRENDS * PHASES)], Situation.Trend.values()[index / PHASES % TRENDS],
                Situation.Phase.values()[index % PHASES]);
    }

    /** Price move in percent when bought at the open after the day and sold at the close {@code days} trading days after it. */
    private static double move(ShareSignals share, int index, int days) {
        return (share.close()[index + days] / (double) share.open()[index + 1] - 1) * 100;
    }

    /** Shares this rests on. */
    int securities() {
        return securities[0];
    }

    LocalDate newestDay() {
        return day(to[0]);
    }

    /** How a market was doing on its newest day; {@code ANY} while its history is too short to tell. */
    Situation.Phase phase(Situation.Market market) {
        int last = to[market.ordinal()];
        return last < 0 ? Situation.Phase.ANY : Situation.Phase.values()[phases[market.ordinal()][last]];
    }

    // ── What is known about each day ────────────────────────────

    /** The phase of a market on each day, from the average move of its shares; 0 where that cannot be told yet. */
    private byte[] phases(int market) {
        byte[] phases = new byte[dates];
        double[] sum = new double[dates];
        int[] count = new int[dates];
        for (ShareSignals share : shares) {
            if (market(share) != market) continue;
            for (int i = 1; i < share.size(); i++) {
                double move = share.close()[i] / (double) share.close()[i - 1] - 1;
                // A single share must not lift the average of the market; moves like these are deals or mistakes.
                sum[at(share, i)] += Math.max(-0.5, Math.min(0.5, move));
                count[at(share, i)]++;
            }
        }
        int traded = 0;
        int[] dateOf = new int[dates];
        double[] level = new double[dates];
        double value = 100;
        for (int date = 0; date < dates; date++) {
            if (count[date] == 0) continue;
            value *= 1 + sum[date] / count[date];
            dateOf[traded] = date;
            level[traded++] = value;
        }
        // Same order: rising, mixed, falling like up, sideways, down.
        byte[] trend = TrendState.of(Arrays.copyOf(level, traded));
        for (int i = 0; i < traded; i++) phases[dateOf[i]] = trend[i];
        return phases;
    }

    private byte[][] cells() {
        byte[][] groups = new byte[shares.size()][];
        float[][] volatility = new float[shares.size()][];
        for (int s = 0; s < shares.size(); s++) {
            groups[s] = new byte[shares.get(s).size()];
            volatility[s] = volatility(shares.get(s));
        }
        int[] next = new int[shares.size()];
        float[] today = new float[shares.size()];
        int[] who = new int[shares.size()];
        for (int market = 0; market < MARKETS; market++) {
            Arrays.fill(next, 0);
            for (int date = 0; date < dates; date++) {
                int present = 0;
                int known = 0;
                for (int s = 0; s < shares.size(); s++) {
                    ShareSignals share = shares.get(s);
                    if (market(share) != market || next[s] >= share.size() || at(share, next[s]) != date) continue;
                    who[present++] = s;
                    float value = volatility[s][next[s]];
                    if (!Float.isNaN(value)) today[known++] = value;
                }
                if (present == 0) continue;
                Arrays.sort(today, 0, known);
                float calm = known < 3 ? Float.NEGATIVE_INFINITY : today[known / 3];
                float restless = known < 3 ? Float.POSITIVE_INFINITY : today[known * 2 / 3];
                for (int k = 0; k < present; k++) {
                    int s = who[k];
                    int i = next[s]++;
                    float value = volatility[s][i];
                    int third = Float.isNaN(value) ? 1 : value < calm ? 0 : value >= restless ? 2 : 1;
                    groups[s][i] = (byte) ((market * TRENDS + shares.get(s).trend()[i]) * VOLATILITIES + third);
                }
            }
        }
        return groups;
    }

    /** Usual size of a daily move over the last {@value #VOLATILITY_DAYS} days; NaN before there are enough. */
    private static float[] volatility(ShareSignals share) {
        float[] volatility = new float[share.size()];
        double sum = 0;
        double[] moves = new double[share.size()];
        for (int i = 0; i < volatility.length; i++) {
            if (i > 0) moves[i] = Math.abs(share.close()[i] / (double) share.close()[i - 1] - 1);
            sum += moves[i];
            if (i >= VOLATILITY_DAYS) sum -= moves[i - VOLATILITY_DAYS];
            volatility[i] = i >= VOLATILITY_DAYS ? (float) (sum / VOLATILITY_DAYS) : Float.NaN;
        }
        return volatility;
    }

    private int key(int cell, int horizon, int date) {
        return (cell * HORIZONS.length + horizon) * dates + date;
    }

    /** What happened after every day of every share, signal or not. */
    private void everyDay() {
        double[][] sum = new double[SITUATIONS][HORIZONS.length];
        long[][] count = new long[SITUATIONS][HORIZONS.length];
        for (int s = 0; s < shares.size(); s++) {
            ShareSignals share = shares.get(s);
            int market = market(share);
            for (int i = 0; i + 1 < share.size(); i++) {
                int date = at(share, i);
                int cell = cells[s][i];
                int trend = share.trend()[i];
                int phase = phases[market][date];
                for (int h = 0; h < HORIZONS.length && i + HORIZONS[h] < share.size(); h++) {
                    double move = move(share, i, HORIZONS[h]);
                    int key = key(cell, h, date);
                    allCount[key]++;
                    allSum[key] += move;
                    allHigher[key] += higher(move);
                    for (int m = 0; m <= 1; m++) for (int t = 0; t <= 1; t++) for (int p = 0; p <= 1; p++) {
                        if (m == 1 && market == 0 || t == 1 && trend == 0 || p == 1 && phase == 0) continue;
                        int situation = situation(m * market, t * trend, p * phase);
                        sum[situation][h] += move;
                        count[situation][h]++;
                    }
                }
            }
        }
        for (int situation = 0; situation < SITUATIONS; situation++) {
            for (int h = 0; h < HORIZONS.length; h++) {
                anyDay[situation][h] = count[situation][h] == 0 ? 0 : sum[situation][h] / count[situation][h];
            }
        }
    }

    private static double higher(double move) {
        return move > 0 ? 1 : move < 0 ? 0 : 0.5;
    }

    // ── One signal ──────────────────────────────────────────────

    /** The arrays one thread needs to measure signals one after the other. */
    final class Workspace {
        private final int[] count = new int[allCount.length];
        private final double[] sum = new double[allCount.length];
        private final double[] higher = new double[allCount.length];
        private final double[] usual = new double[allCount.length];
        private int[] touched = new int[4096];
        private int touches;
        private final int[] perDate = new int[SITUATIONS * dates];
        private final double[] difference = new double[SITUATIONS * dates];
        private final int[] bins = new int[SITUATIONS * BINS];
        private final double[] before = new double[dates + 1];
        private final double[] weighted = new double[dates + 1];

        private void touch(int key) {
            if (touches == touched.length) touched = Arrays.copyOf(touched, touches * 2);
            touched[touches++] = key;
        }
    }

    Workspace workspace() {
        return new Workspace();
    }

    /** The reports of one signal, one per situation it was seen in and always one for all of them together. */
    List<EvidenceReport> measure(EvidenceSubject subject, Workspace w) {
        Outcome[][] outcomes = new Outcome[SITUATIONS][HORIZONS.length];
        for (int h = 0; h < HORIZONS.length; h++) {
            collect(subject.id(), h, w);
            double[] usualSum = new double[SITUATIONS];
            double[] usualHigher = new double[SITUATIONS];
            double[] sum = new double[SITUATIONS];
            double[] higher = new double[SITUATIONS];
            compare(h, w, sum, higher, usualSum, usualHigher);
            count(subject.id(), h, w);
            for (int situation = 0; situation < SITUATIONS; situation++) {
                outcomes[situation][h] = outcome(situation, h, w, sum[situation], higher[situation], usualSum[situation], usualHigher[situation]);
            }
            clear(w);
        }
        List<EvidenceReport> reports = new ArrayList<>();
        for (int situation = 0; situation < SITUATIONS; situation++) {
            if (situation != 0 && Arrays.stream(outcomes[situation]).allMatch(outcome -> outcome.cases() == 0)) continue;
            int market = situation / (TRENDS * PHASES);
            reports.add(new EvidenceReport(subject, situation(situation), securities[market], day(from[market]), day(border[market]), day(to[market]),
                    costs, List.of(outcomes[situation])));
        }
        return reports;
    }

    private LocalDate day(int date) {
        return LocalDate.ofEpochDay(calendar[Math.max(0, Math.min(dates - 1, date))]);
    }

    /** Adds up the moves after the signal per group of comparable shares and day. */
    private void collect(String subject, int h, Workspace w) {
        int days = HORIZONS[h];
        for (int s = 0; s < shares.size(); s++) {
            ShareSignals share = shares.get(s);
            int[] indices = share.signals().get(subject);
            if (indices == null) continue;
            for (int i : indices) {
                if (i + days >= share.size()) break;
                double move = move(share, i, days);
                int key = key(cells[s][i], h, at(share, i));
                if (w.count[key]++ == 0) w.touch(key);
                w.sum[key] += move;
                w.higher[key] += higher(move);
            }
        }
    }

    /** Sets each group against the comparable shares without the signal and spreads the result over the situations. */
    private void compare(int h, Workspace w, double[] sum, double[] higher, double[] usualSum, double[] usualHigher) {
        for (int k = 0; k < w.touches; k++) {
            int key = w.touched[k];
            int date = key % dates;
            int cell = key / dates / HORIZONS.length;
            int trendCell = cell - cell % VOLATILITIES;
            int marketCell = cell - cell % (TRENDS * VOLATILITIES);
            // Fewer alike shares than needed that day: take those with any volatility, then with any trend.
            double[] usual = others(w, h, date, cell, 1);
            if (usual == null) usual = others(w, h, date, trendCell, VOLATILITIES);
            if (usual == null) usual = others(w, h, date, marketCell, TRENDS * VOLATILITIES);
            if (usual == null) {
                w.usual[key] = Double.NaN;
                continue;
            }
            w.usual[key] = usual[0];
            int market = cell / (TRENDS * VOLATILITIES);
            int trend = cell / VOLATILITIES % TRENDS;
            int phase = phases[market][date];
            int count = w.count[key];
            double difference = w.sum[key] - count * usual[0];
            for (int m = 0; m <= 1; m++) for (int t = 0; t <= 1; t++) for (int p = 0; p <= 1; p++) {
                if (m == 1 && market == 0 || t == 1 && trend == 0 || p == 1 && phase == 0) continue;
                int situation = situation(m * market, t * trend, p * phase);
                w.perDate[situation * dates + date] += count;
                w.difference[situation * dates + date] += difference;
                sum[situation] += w.sum[key];
                higher[situation] += w.higher[key];
                usualSum[situation] += count * usual[0];
                usualHigher[situation] += count * usual[1];
            }
        }
    }

    /** Average move and share that rose among the shares of some groups without the signal; null when there are too few. */
    private double[] others(Workspace w, int h, int date, int firstCell, int cells) {
        int count = 0;
        double sum = 0;
        double higher = 0;
        for (int cell = firstCell; cell < firstCell + cells; cell++) {
            int key = key(cell, h, date);
            count += allCount[key] - w.count[key];
            sum += allSum[key] - w.sum[key];
            higher += allHigher[key] - w.higher[key];
        }
        return count < COMPARED ? null : new double[] {sum / count, higher / count};
    }

    /** Counts the moves per tenth of a percent, for the median; only the cases that could be compared. */
    private void count(String subject, int h, Workspace w) {
        int days = HORIZONS[h];
        for (int s = 0; s < shares.size(); s++) {
            ShareSignals share = shares.get(s);
            int[] indices = share.signals().get(subject);
            if (indices == null) continue;
            int market = market(share);
            for (int i : indices) {
                if (i + days >= share.size()) break;
                int date = at(share, i);
                if (Double.isNaN(w.usual[key(cells[s][i], h, date)])) continue;
                int bin = (int) Math.max(0, Math.min(BINS - 1, Math.floor(move(share, i, days) / BIN) + BINS / 2));
                int trend = share.trend()[i];
                int phase = phases[market][date];
                for (int m = 0; m <= 1; m++) for (int t = 0; t <= 1; t++) for (int p = 0; p <= 1; p++) {
                    if (m == 1 && market == 0 || t == 1 && trend == 0 || p == 1 && phase == 0) continue;
                    w.bins[situation(m * market, t * trend, p * phase) * BINS + bin]++;
                }
            }
        }
    }

    private static double median(int[] bins, int offset, int cases) {
        int seen = 0;
        for (int bin = 0; bin < BINS; bin++) {
            int here = bins[offset + bin];
            if (here > 0 && 2 * (seen + here) >= cases) {
                // Within the bin the cases are taken as evenly spread.
                double inside = (cases / 2.0 - seen) / here;
                return (bin - BINS / 2 + inside) * BIN;
            }
            seen += here;
        }
        return 0;
    }

    private void clear(Workspace w) {
        for (int k = 0; k < w.touches; k++) {
            int key = w.touched[k];
            w.count[key] = 0;
            w.sum[key] = 0;
            w.higher[key] = 0;
            w.usual[key] = 0;
        }
        w.touches = 0;
        Arrays.fill(w.perDate, 0);
        Arrays.fill(w.difference, 0);
        Arrays.fill(w.bins, 0);
    }

    // ── The statement ───────────────────────────────────────────

    /**
     * A difference to the usual move and how sure it is.
     *
     * @param stretches how many separate stretches of time the cases amount to
     * @param error     standard error of the mean
     */
    private record Difference(int cases, int dates, double stretches, double mean, double error) {
        /** Probability that chance alone gives a difference at least this large in the given direction. */
        double chance(int direction) {
            return error > 0 ? Student.above(direction * mean / error, stretches - 1) : 1;
        }
    }

    private Outcome outcome(int situation, int h, Workspace w, double sum, double higher, double usualSum, double usualHigher) {
        int days = HORIZONS[h];
        Difference all = difference(w, situation, 0, dates, days);
        if (all.cases() == 0) return new Outcome(days, 0, 0, 0, 0, 0, 0, 0, 0, 0, anyDay[situation][h], 0, 0, Verdict.TOO_FEW);
        // Holidays differ between markets, so a little more than the holding time is kept clear before the border.
        int border = this.border[situation / (TRENDS * PHASES)];
        Difference find = difference(w, situation, 0, Math.max(0, border - days - days / 10 - 1), days);
        Difference check = difference(w, situation, border, dates, days);
        double reach = all.stretches() > 1 ? Student.limit(0.025, all.stretches() - 1) * all.error() : Double.POSITIVE_INFINITY;
        double n = all.cases();
        return new Outcome(days, all.cases(), all.dates(), sum / n, median(w.bins, situation * BINS, all.cases()), 100 * higher / n,
                usualSum / n, 100 * usualHigher / n, all.mean() - reach, all.mean() + reach, anyDay[situation][h], check.cases(),
                check.mean(), verdict(situation, all, find, check, reach));
    }

    private static Verdict verdict(int situation, Difference all, Difference find, Difference check, double reach) {
        boolean enough = all.cases() >= Outcome.FEWEST_CASES && all.stretches() >= FEWEST_STRETCHES && find.cases() >= Outcome.FEWEST_CASES / 2
                && find.stretches() >= FEWEST_STRETCHES / 2 && check.cases() >= Outcome.FEWEST_CASES / 4 && check.stretches() >= FEWEST_STRETCHES / 4;
        if (!enough) return Verdict.TOO_FEW;
        int direction = find.mean() > 0 ? 1 : -1;
        boolean found = find.chance(direction) < FIND_CHANCE / alike(situation);
        boolean held = check.chance(direction) < CHECK_CHANCE;
        boolean clear = direction * all.mean() - reach > 0;
        if (!(found && held && clear)) return Verdict.NO_DIFFERENCE;
        return direction > 0 ? Verdict.BETTER : Verdict.WORSE;
    }

    /** How many situations are as narrow as this one: every one of them is a further try at a lucky find. */
    private static int alike(int situation) {
        int market = situation / (TRENDS * PHASES), trend = situation / PHASES % TRENDS, phase = situation % PHASES;
        int fixed = (market > 0 ? 1 : 0) + (trend > 0 ? 1 : 0) + (phase > 0 ? 1 : 0);
        return switch (fixed) {
            case 0 -> 1;
            case 1 -> 9;
            default -> 27;
        };
    }

    /**
     * The average difference between two dates of the calendar and its standard error.
     *
     * <p>The deviations of one day are added up before they are squared, because shares move together.
     * Holding times that overlap share part of their moves, so the products of days closer together than
     * the holding time are added. That sum is right on average but restless with few days; the smoother
     * estimate with fading weights and the plain one without overlap serve as lower bounds.
     */
    private Difference difference(Workspace w, int situation, int from, int to, int days) {
        int offset = situation * dates;
        int cases = 0;
        int traded = 0;
        double sum = 0;
        double squares = 0;
        int stretch = 0;
        int stretchEnd = from + days;
        for (int date = from; date < to; date++) {
            if (date >= stretchEnd) {
                squares += (double) stretch * stretch;
                stretch = 0;
                stretchEnd = date + days;
            }
            int here = w.perDate[offset + date];
            if (here == 0) continue;
            cases += here;
            traded++;
            stretch += here;
            sum += w.difference[offset + date];
        }
        squares += (double) stretch * stretch;
        if (cases == 0) return new Difference(0, 0, 0, 0, 0);
        double mean = sum / cases;
        double stretches = (double) cases * cases / squares;
        if (stretches <= 1.5) return new Difference(cases, traded, stretches, mean, 0);
        w.before[from] = 0;
        w.weighted[from] = 0;
        for (int date = from; date < to; date++) {
            double deviation = w.difference[offset + date] - mean * w.perDate[offset + date];
            w.before[date + 1] = w.before[date] + deviation;
            w.weighted[date + 1] = w.weighted[date] + deviation * (date - from);
        }
        int reach = days == 1 ? 0 : days;
        int wide = 2 * days;
        double fade = wide + 1.0;
        double own = 0;
        double shared = 0;
        double faded = 0;
        for (int date = from; date < to; date++) {
            if (w.perDate[offset + date] == 0) continue;
            double deviation = w.before[date + 1] - w.before[date];
            own += deviation * deviation;
            int near = Math.min(to, date + 1 + reach);
            shared += 2 * deviation * (w.before[near] - w.before[date + 1]);
            int far = Math.min(to, date + 1 + wide);
            faded += 2 * deviation * ((1 + (date - from) / fade) * (w.before[far] - w.before[date + 1])
                    - (w.weighted[far] - w.weighted[date + 1]) / fade);
        }
        double variance = Math.max(own, Math.max(own + shared, own + faded));
        return new Difference(cases, traded, stretches, mean, Math.sqrt(variance * stretches / (stretches - 1)) / cases);
    }
}
