package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.strategy.StrategyContext;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;

import java.util.Map;
import java.util.function.Function;

/**
 * The chart strategies of the catalogue. Each rule marks, bar by bar and from the past only, the
 * bars whose close speaks for rising or for falling prices. The same marks serve two strategies:
 * the entry strategy buys on the rising ones, the exit strategy closes a purchase on the first
 * falling one after it. A falling mark is only ever a reason to sell what was bought, never to bet
 * on falling prices.
 *
 * <p>All rules decide at the close of a bar. Where the well-known description of a strategy
 * enters with a stop order inside the next bar, the rule here waits for a close beyond that level.
 */
final class CatalogRules {
    private CatalogRules() {
    }

    /** One rule's marks: +1 long, -1 short, 0 nothing, with the reason in words. */
    static final class Marks {
        final int[] side;
        final String[] why;
        /** First bar that may carry a mark: the last bar of the shortest history the rule accepts. */
        final int first;

        Marks(int n, int need) {
            side = new int[n];
            why = new String[n];
            first = need - 1;
        }

        void longAt(int i, String reason) {
            side[i] = 1;
            why[i] = reason;
        }

        void shortAt(int i, String reason) {
            side[i] = -1;
            why[i] = reason;
        }
    }

    // ── Entry and exit on the same marks ────────────────────────

    static void entry(Run run, Function<Run, Marks> rule) {
        if (run.counterSide()) {
            counterSignals(run, rule);
            return;
        }
        if (!run.longOnly()) return;
        Marks marks = rule.apply(run);
        if (marks == null) return;
        // A mark on a bar the shortest accepted history could not have delivered live is left out,
        // so a scan over the history never contains an entry the live evaluation could not give.
        for (int i = marks.first; i < run.n; i++) {
            // The thesis as it stood at that bar decides, so a later revision rewrites no earlier decision.
            if (marks.side[i] <= 0 || thesisSide(run, run.closedAt[i]) < 0) continue;
            if (!run.mayStart(i) || run.thesisBlock(run.closedAt[i]) != null) continue;
            Run.Watch watch = run.watch(i).level("entryReference", run.close[i]).say(marks.why[i]);
            run.confirm(watch, StrategySignal.Type.ENTRY, Direction.LONG, OrderIntent.ENTRY, run.closedAt[i], run.close[i], null);
            if (run.planId != null) return;
        }
    }

    /** Every falling mark of the rule as an exit, whether something is held or not; see {@link StrategyScan#sells}. */
    private static void counterSignals(Run run, Function<Run, Marks> rule) {
        Marks marks = rule.apply(run);
        if (marks == null) return;
        for (int i = marks.first; i < run.n; i++) {
            if (marks.side[i] >= 0) continue;
            Run.Watch watch = run.watch(i).level("exitReference", run.close[i]).say(marks.why[i]);
            run.confirm(watch, StrategySignal.Type.EXIT, Direction.LONG, OrderIntent.PATTERN_EXIT, run.closedAt[i], run.close[i], null);
        }
    }

    /** Side the plan's thesis asked for at a moment: +1 long, -1 short, 0 without a plan version then. */
    private static int thesisSide(Run run, java.time.Instant at) {
        return run.context.plan().flatMap(plan -> plan.versionAt(at))
                .map(version -> version.thesis().direction() == Direction.SHORT ? -1 : 1).orElse(0);
    }

    static void exit(Run run, Function<Run, Marks> rule) {
        if (run.context.position().isEmpty()) {
            run.findings.add(Finding.blocking(StrategyCodes.POSITION_REQUIRED,
                    "„" + run.definition.name() + "“ braucht eine offene Position mit Einstiegszeit und Einstiegskurs."));
            return;
        }
        StrategyContext.Position position = run.context.position().get();
        if (position.entryTime() == null || position.entryPrice() == null || position.entryPrice().signum() <= 0) {
            run.findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Einstiegszeit oder Einstiegskurs der Position fehlen."));
            return;
        }
        Marks marks = rule.apply(run);
        if (marks == null) return;
        int from = 0;
        while (from < run.n && !run.closedAt[from].isAfter(position.entryTime())) from++;
        Run.Watch watch = run.watch(run.spec, position.entryTime(), from).level("entryPrice", position.entryPrice().doubleValue());
        for (int i = Math.max(from, marks.first); i < run.n; i++) {
            if (marks.side[i] >= 0) continue;
            watch.say(marks.why[i]).level("exitReference", run.close[i]);
            run.confirm(watch, StrategySignal.Type.EXIT, Direction.LONG, OrderIntent.PATTERN_EXIT, run.closedAt[i], run.close[i], null);
            return;
        }
    }

    // ── Helpers ─────────────────────────────────────────────────

    private static Marks start(Run run, int need) {
        if (run.n < need) {
            run.tooShort("abgeschlossenen Kerzen", run.n, need);
            return null;
        }
        return new Marks(run.n, need);
    }

    private static boolean known(double... values) {
        for (double value : values) {
            if (Double.isNaN(value)) return false;
        }
        return true;
    }

    private static boolean crossesUp(double[] a, double[] b, int i) {
        return known(a[i - 1], b[i - 1], a[i], b[i]) && a[i - 1] <= b[i - 1] && a[i] > b[i];
    }

    private static boolean crossesDown(double[] a, double[] b, int i) {
        return known(a[i - 1], b[i - 1], a[i], b[i]) && a[i - 1] >= b[i - 1] && a[i] < b[i];
    }

    private static double[] line(Run run, IndicatorType type, String line, Map<String, Double> parameters) {
        return run.indicator(type, line, run.bars, parameters);
    }

    private static String t(double value) {
        return Run.text(value);
    }

    // ── 1, 7, 12: single-bar patterns ───────────────────────────

    /** Rising bar that opens above the previous close, or falling bar that opens below it. */
    static Marks barUpDown(Run run) {
        Marks marks = start(run, 2);
        if (marks == null) return null;
        for (int i = 1; i < run.n; i++) {
            if (run.close[i] > run.open[i] && run.open[i] > run.close[i - 1]) {
                marks.longAt(i, "Steigende Kerze (Schluss " + t(run.close[i]) + " über Eröffnung " + t(run.open[i]) + "), Eröffnung über dem Vorschluss " + t(run.close[i - 1]) + ".");
            } else if (run.close[i] < run.open[i] && run.open[i] < run.close[i - 1]) {
                marks.shortAt(i, "Fallende Kerze (Schluss " + t(run.close[i]) + " unter Eröffnung " + t(run.open[i]) + "), Eröffnung unter dem Vorschluss " + t(run.close[i - 1]) + ".");
            }
        }
        return marks;
    }

    static Marks insideBar(Run run) {
        Marks marks = start(run, 2);
        if (marks == null) return null;
        for (int i = 1; i < run.n; i++) {
            if (!(run.high[i] < run.high[i - 1] && run.low[i] > run.low[i - 1])) continue;
            String range = "Kerze liegt innerhalb der Vorkerze (" + t(run.low[i - 1]) + " bis " + t(run.high[i - 1]) + ")";
            if (run.close[i] > run.open[i]) marks.longAt(i, range + " und schließt über ihrer Eröffnung.");
            else if (run.close[i] < run.open[i]) marks.shortAt(i, range + " und schließt unter ihrer Eröffnung.");
        }
        return marks;
    }

    static Marks outsideBar(Run run) {
        Marks marks = start(run, 2);
        if (marks == null) return null;
        for (int i = 1; i < run.n; i++) {
            if (!(run.high[i] > run.high[i - 1] && run.low[i] < run.low[i - 1])) continue;
            String range = "Kerze umschließt die Vorkerze (" + t(run.low[i - 1]) + " bis " + t(run.high[i - 1]) + ")";
            if (run.close[i] > run.open[i]) marks.longAt(i, range + " und schließt über ihrer Eröffnung.");
            else if (run.close[i] < run.open[i]) marks.shortAt(i, range + " und schließt unter ihrer Eröffnung.");
        }
        return marks;
    }

    // ── 5: consecutive closes ───────────────────────────────────

    static Marks consecutive(Run run) {
        int upBars = run.whole("upBars");
        int downBars = run.whole("downBars");
        Marks marks = start(run, Math.min(upBars, downBars) + 1);
        if (marks == null) return null;
        int ups = 0;
        int downs = 0;
        for (int i = 1; i < run.n; i++) {
            ups = run.close[i] > run.close[i - 1] ? ups + 1 : 0;
            downs = run.close[i] < run.close[i - 1] ? downs + 1 : 0;
            if (ups == upBars) marks.longAt(i, upBars + " steigende Schlusskurse in Folge.");
            else if (downs == downBars) marks.shortAt(i, downBars + " fallende Schlusskurse in Folge.");
        }
        return marks;
    }

    // ── 3, 8: bands ─────────────────────────────────────────────

    /** Close back above the lower band is long, close back below the upper band is short. */
    static Marks bollingerDirected(Run run) {
        int period = run.whole("period");
        Marks marks = start(run, period + 1);
        if (marks == null) return null;
        Map<String, Double> band = Map.of("period", (double) period, "deviations", run.number("deviations"));
        double[] lower = line(run, IndicatorType.BOLLINGER, "lower", band);
        double[] upper = line(run, IndicatorType.BOLLINGER, "upper", band);
        for (int i = 1; i < run.n; i++) {
            if (!known(lower[i - 1], lower[i], upper[i - 1], upper[i])) continue;
            if (run.close[i - 1] < lower[i - 1] && run.close[i] >= lower[i]) {
                marks.longAt(i, "Schluss " + t(run.close[i]) + " zurück über dem unteren Bollinger-Band " + t(lower[i]) + ".");
            } else if (run.close[i - 1] > upper[i - 1] && run.close[i] <= upper[i]) {
                marks.shortAt(i, "Schluss " + t(run.close[i]) + " zurück unter dem oberen Bollinger-Band " + t(upper[i]) + ".");
            }
        }
        return marks;
    }

    /** Close breaks out of the channel of EMA plus and minus a multiple of the ATR. */
    static Marks keltner(Run run) {
        int emaPeriod = run.whole("emaPeriod");
        int atrPeriod = run.whole("atrPeriod");
        double multiple = run.number("multiple");
        Marks marks = start(run, Math.max(emaPeriod, atrPeriod + 1) + 1);
        if (marks == null) return null;
        double[] ema = line(run, IndicatorType.EMA, "value", Map.of("period", (double) emaPeriod));
        double[] atr = run.atr(atrPeriod);
        double[] upper = new double[run.n];
        double[] lower = new double[run.n];
        for (int i = 0; i < run.n; i++) {
            upper[i] = ema[i] + multiple * atr[i];
            lower[i] = ema[i] - multiple * atr[i];
        }
        for (int i = 1; i < run.n; i++) {
            if (crossesUp(run.close, upper, i)) marks.longAt(i, "Schluss " + t(run.close[i]) + " über dem oberen Keltner-Kanal " + t(upper[i]) + ".");
            else if (crossesDown(run.close, lower, i)) marks.shortAt(i, "Schluss " + t(run.close[i]) + " unter dem unteren Keltner-Kanal " + t(lower[i]) + ".");
        }
        return marks;
    }

    // ── 9, 10, 18, 19: oscillators ──────────────────────────────

    static Marks macd(Run run) {
        int fast = run.whole("fast");
        int slow = run.whole("slow");
        int signal = run.whole("signal");
        if (fast >= slow) {
            run.findings.add(Finding.blocking(StrategyCodes.PARAMETER_RANGE, "Die schnelle Periode muss kleiner sein als die langsame."));
            return null;
        }
        Marks marks = start(run, slow + signal);
        if (marks == null) return null;
        Map<String, Double> parameters = Map.of("fast", (double) fast, "slow", (double) slow, "signal", (double) signal);
        double[] macd = line(run, IndicatorType.MACD, "macd", parameters);
        double[] line = line(run, IndicatorType.MACD, "signal", parameters);
        for (int i = 1; i < run.n; i++) {
            if (crossesUp(macd, line, i)) marks.longAt(i, "MACD " + t(macd[i]) + " kreuzt die Signallinie " + t(line[i]) + " nach oben.");
            else if (crossesDown(macd, line, i)) marks.shortAt(i, "MACD " + t(macd[i]) + " kreuzt die Signallinie " + t(line[i]) + " nach unten.");
        }
        return marks;
    }

    /** Momentum above zero and rising is long, below zero and falling is short; marked when that begins. */
    static Marks momentum(Run run) {
        int period = run.whole("period");
        Marks marks = start(run, period + 2);
        if (marks == null) return null;
        int previous = 0;
        for (int i = period + 1; i < run.n; i++) {
            double now = run.close[i] - run.close[i - period];
            double before = run.close[i - 1] - run.close[i - 1 - period];
            int state = now > 0 && now > before ? 1 : now < 0 && now < before ? -1 : 0;
            if (state == 1 && previous != 1) marks.longAt(i, "Momentum(" + period + ") " + t(now) + " über null und steigend (zuvor " + t(before) + ").");
            else if (state == -1 && previous != -1) marks.shortAt(i, "Momentum(" + period + ") " + t(now) + " unter null und fallend (zuvor " + t(before) + ").");
            previous = state;
        }
        return marks;
    }

    static Marks rsi(Run run) {
        int period = run.whole("period");
        double oversold = run.number("oversold");
        double overbought = run.number("overbought");
        Marks marks = start(run, period + 2);
        if (marks == null) return null;
        double[] rsi = line(run, IndicatorType.RSI, "value", Map.of("period", (double) period));
        for (int i = 1; i < run.n; i++) {
            if (!known(rsi[i - 1], rsi[i])) continue;
            if (rsi[i - 1] <= oversold && rsi[i] > oversold) marks.longAt(i, "RSI(" + period + ") " + t(rsi[i]) + " kreuzt " + t(oversold) + " nach oben.");
            else if (rsi[i - 1] >= overbought && rsi[i] < overbought) marks.shortAt(i, "RSI(" + period + ") " + t(rsi[i]) + " kreuzt " + t(overbought) + " nach unten.");
        }
        return marks;
    }

    static Marks stochasticSlow(Run run) {
        int period = run.whole("period");
        int smoothing = run.whole("smoothing");
        int signal = run.whole("signal");
        double oversold = run.number("oversold");
        double overbought = run.number("overbought");
        Marks marks = start(run, period + smoothing + signal);
        if (marks == null) return null;
        Map<String, Double> parameters = Map.of("period", (double) period, "smoothing", (double) smoothing, "signal", (double) signal);
        double[] k = line(run, IndicatorType.STOCHASTIC_SLOW, "k", parameters);
        double[] d = line(run, IndicatorType.STOCHASTIC_SLOW, "d", parameters);
        for (int i = 1; i < run.n; i++) {
            if (crossesUp(k, d, i) && k[i] < oversold) marks.longAt(i, "%K " + t(k[i]) + " kreuzt %D " + t(d[i]) + " nach oben, unter " + t(oversold) + ".");
            else if (crossesDown(k, d, i) && k[i] > overbought) marks.shortAt(i, "%K " + t(k[i]) + " kreuzt %D " + t(d[i]) + " nach unten, über " + t(overbought) + ".");
        }
        return marks;
    }

    // ── 11, 22: moving averages ─────────────────────────────────

    /** Close crosses its average and stays beyond it for the confirming bars. */
    static Marks maCrossover(Run run) {
        int period = run.whole("period");
        int confirm = run.whole("confirmBars");
        Marks marks = start(run, period + confirm);
        if (marks == null) return null;
        double[] sma = line(run, IndicatorType.SMA, "value", Map.of("period", (double) period));
        for (int i = confirm; i < run.n; i++) {
            if (!known(sma[i - confirm])) continue;
            boolean above = run.close[i - confirm] <= sma[i - confirm];
            boolean below = run.close[i - confirm] >= sma[i - confirm];
            for (int j = i - confirm + 1; j <= i; j++) {
                above &= run.close[j] > sma[j];
                below &= run.close[j] < sma[j];
            }
            String bars = confirm == 1 ? "" : " seit " + confirm + " Kerzen";
            if (above) marks.longAt(i, "Schluss " + t(run.close[i]) + bars + " über dem Durchschnitt(" + period + ") " + t(sma[i]) + ".");
            else if (below) marks.shortAt(i, "Schluss " + t(run.close[i]) + bars + " unter dem Durchschnitt(" + period + ") " + t(sma[i]) + ".");
        }
        return marks;
    }

    static Marks twoMaCrossover(Run run) {
        int fast = run.whole("fast");
        int slow = run.whole("slow");
        if (fast >= slow) {
            run.findings.add(Finding.blocking(StrategyCodes.PARAMETER_RANGE, "Die schnelle Periode muss kleiner sein als die langsame."));
            return null;
        }
        Marks marks = start(run, slow + 1);
        if (marks == null) return null;
        double[] quick = line(run, IndicatorType.SMA, "value", Map.of("period", (double) fast));
        double[] calm = line(run, IndicatorType.SMA, "value", Map.of("period", (double) slow));
        for (int i = 1; i < run.n; i++) {
            if (crossesUp(quick, calm, i)) marks.longAt(i, "Durchschnitt(" + fast + ") " + t(quick[i]) + " kreuzt Durchschnitt(" + slow + ") " + t(calm[i]) + " nach oben.");
            else if (crossesDown(quick, calm, i)) marks.shortAt(i, "Durchschnitt(" + fast + ") " + t(quick[i]) + " kreuzt Durchschnitt(" + slow + ") " + t(calm[i]) + " nach unten.");
        }
        return marks;
    }

    // ── 13, 20: trend followers ─────────────────────────────────

    static Marks parabolicSar(Run run) {
        Marks marks = start(run, 5);
        if (marks == null) return null;
        double[] sar = line(run, IndicatorType.PARABOLIC_SAR, "value", Map.of("step", run.number("step"), "maximum", run.number("maximum")));
        for (int i = 1; i < run.n; i++) {
            if (crossesUp(run.close, sar, i)) marks.longAt(i, "Parabolic SAR " + t(sar[i]) + " wechselt unter den Schluss " + t(run.close[i]) + ".");
            else if (crossesDown(run.close, sar, i)) marks.shortAt(i, "Parabolic SAR " + t(sar[i]) + " wechselt über den Schluss " + t(run.close[i]) + ".");
        }
        return marks;
    }

    static Marks supertrend(Run run) {
        int period = run.whole("period");
        Marks marks = start(run, period + 2);
        if (marks == null) return null;
        Map<String, Double> parameters = Map.of("period", (double) period, "multiplier", run.number("multiplier"));
        double[] up = line(run, IndicatorType.SUPERTREND, "up", parameters);
        double[] down = line(run, IndicatorType.SUPERTREND, "down", parameters);
        // As the indicator draws it: a bar is in the uptrend when it closes on or above the line.
        int previous = 0;
        for (int i = 0; i < run.n; i++) {
            double value = Double.isNaN(up[i]) ? down[i] : up[i];
            if (Double.isNaN(value)) continue;
            int trend = run.close[i] >= value ? 1 : -1;
            if (previous == -1 && trend == 1) marks.longAt(i, "Supertrend wechselt in den Aufwärtstrend (Linie " + t(value) + ", Schluss " + t(run.close[i]) + ").");
            else if (previous == 1 && trend == -1) marks.shortAt(i, "Supertrend wechselt in den Abwärtstrend (Linie " + t(value) + ", Schluss " + t(run.close[i]) + ").");
            previous = trend;
        }
        return marks;
    }

    // ── 14, 15: pivots ──────────────────────────────────────────

    private static boolean pivotLow(Run run, int j, int left, int right) {
        for (int k = j - left; k <= j + right; k++) {
            if (k != j && run.low[k] <= run.low[j]) return false;
        }
        return true;
    }

    private static boolean pivotHigh(Run run, int j, int left, int right) {
        for (int k = j - left; k <= j + right; k++) {
            if (k != j && run.high[k] >= run.high[j]) return false;
        }
        return true;
    }

    /** A confirmed pivot low is long, a confirmed pivot high is short. */
    static Marks pivotExtension(Run run) {
        int left = run.whole("leftBars");
        int right = run.whole("rightBars");
        Marks marks = start(run, left + right + 1);
        if (marks == null) return null;
        for (int i = left + right; i < run.n; i++) {
            int j = i - right;
            if (pivotLow(run, j, left, right)) marks.longAt(i, "Tiefpunkt " + t(run.low[j]) + " durch " + right + " höhere Tiefs bestätigt.");
            else if (pivotHigh(run, j, left, right)) marks.shortAt(i, "Hochpunkt " + t(run.high[j]) + " durch " + right + " niedrigere Hochs bestätigt.");
        }
        return marks;
    }

    /** First close above the last confirmed pivot high is long, below the last confirmed pivot low is short. */
    static Marks pivotReversal(Run run) {
        int left = run.whole("leftBars");
        int right = run.whole("rightBars");
        Marks marks = start(run, left + right + 2);
        if (marks == null) return null;
        double high = Double.NaN;
        double low = Double.NaN;
        for (int i = left + right; i < run.n; i++) {
            // Levels confirmed with the previous bar are in force for this one.
            if (!Double.isNaN(high) && run.close[i] > high) {
                marks.longAt(i, "Schluss " + t(run.close[i]) + " über dem letzten bestätigten Hochpunkt " + t(high) + ".");
                high = Double.NaN;
            } else if (!Double.isNaN(low) && run.close[i] < low) {
                marks.shortAt(i, "Schluss " + t(run.close[i]) + " unter dem letzten bestätigten Tiefpunkt " + t(low) + ".");
                low = Double.NaN;
            }
            int j = i - right;
            if (pivotHigh(run, j, left, right)) high = run.high[j];
            if (pivotLow(run, j, left, right)) low = run.low[j];
        }
        return marks;
    }

    // ── 16, 23: breakouts ───────────────────────────────────────

    /** Close leaves the range of the highs and lows of the bars before it. */
    static Marks priceChannel(Run run) {
        int period = run.whole("period");
        Marks marks = start(run, period + 1);
        if (marks == null) return null;
        int previous = 0;
        for (int i = period; i < run.n; i++) {
            double top = Double.NEGATIVE_INFINITY;
            double bottom = Double.POSITIVE_INFINITY;
            for (int k = i - period; k < i; k++) {
                top = Math.max(top, run.high[k]);
                bottom = Math.min(bottom, run.low[k]);
            }
            int state = run.close[i] > top ? 1 : run.close[i] < bottom ? -1 : 0;
            if (state == 1 && previous != 1) marks.longAt(i, "Schluss " + t(run.close[i]) + " über dem Hoch der letzten " + period + " Kerzen (" + t(top) + ").");
            else if (state == -1 && previous != -1) marks.shortAt(i, "Schluss " + t(run.close[i]) + " unter dem Tief der letzten " + period + " Kerzen (" + t(bottom) + ").");
            previous = state;
        }
        return marks;
    }

    /** Close further from the previous close than a multiple of the ATR as it stood on the previous bar. */
    static Marks volatilityExpansion(Run run) {
        int period = run.whole("atrPeriod");
        double multiple = run.number("multiple");
        Marks marks = start(run, period + 2);
        if (marks == null) return null;
        double[] atr = run.atr(period);
        for (int i = 1; i < run.n; i++) {
            if (!known(atr[i - 1]) || atr[i - 1] <= 0) continue;
            double distance = multiple * atr[i - 1];
            if (run.close[i] > run.close[i - 1] + distance) {
                marks.longAt(i, "Schluss " + t(run.close[i]) + " mehr als " + t(multiple) + " ATR (" + t(distance) + ") über dem Vorschluss " + t(run.close[i - 1]) + ".");
            } else if (run.close[i] < run.close[i - 1] - distance) {
                marks.shortAt(i, "Schluss " + t(run.close[i]) + " mehr als " + t(multiple) + " ATR (" + t(distance) + ") unter dem Vorschluss " + t(run.close[i - 1]) + ".");
            }
        }
        return marks;
    }
}
