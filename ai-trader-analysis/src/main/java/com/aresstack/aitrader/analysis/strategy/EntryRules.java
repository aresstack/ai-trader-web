package com.aresstack.aitrader.analysis.strategy;

import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.analysis.pattern.SwingPoints;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.data.Bar;
import com.aresstack.aitrader.domain.trading.data.BarSeries;
import com.aresstack.aitrader.domain.trading.plan.Direction;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySignal;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * The entry rules S1 to S4. Each walks the finished bars once; a setup becomes an observation at
 * the close of its first bar and a signal at the close of the bar that confirms it, never earlier.
 */
final class EntryRules {
    private EntryRules() {
    }

    /** Whether a later bar confirms a recovery: close above the previous high and above its own open. */
    private static boolean recovers(Run run, int i) {
        return run.close[i] > run.high[i - 1] && run.close[i] > run.open[i];
    }

    private static void confirmLong(Run run, Run.Watch watch, int i, Double target) {
        watch.level("trigger", run.high[i - 1]).level("entryReference", run.close[i]);
        run.confirm(watch, StrategySignal.Type.ENTRY, Direction.LONG, OrderIntent.ENTRY, run.closedAt[i], run.close[i], target);
    }

    // ── S1: event-driven rebound ────────────────────────────────

    static void eventRebound(Run run) {
        if (run.context.plan().isEmpty()) {
            run.findings.add(Finding.blocking(StrategyCodes.THESIS_REQUIRED,
                    "Dafür braucht es einen Handelsplan mit einer Idee zu diesem Wert."));
            return;
        }
        if (!run.longOnly()) return;
        TradePlan plan = run.context.plan().get();
        int lookback = run.whole("lookback");
        double drop = run.number("dropPercent") / 100.0;
        Instant anchor = run.notBefore;
        int last = -1;
        for (int i = 0; i < run.n && !run.closedAt[i].isAfter(anchor); i++) last = i;
        if (last + 1 < lookback) {
            run.tooShort("abgeschlossenen Kerzen vor der These", last + 1, lookback);
            return;
        }
        double reference = Double.NEGATIVE_INFINITY;
        for (int i = last - lookback + 1; i <= last; i++) reference = Math.max(reference, run.high[i]);
        Double target = plan.versionAt(run.context.asOf()).map(PlanVersion::thesis)
                .map(thesis -> thesis.targetPrice() == null ? null : thesis.targetPrice().doubleValue()).orElse(null);
        Run.Watch watch = null;
        double lowest = Double.NaN;
        for (int i = last + 1; i < run.n; i++) {
            if (run.endOnThesis(watch, run.closedAt[i])) return;
            if (watch == null) {
                if (run.close[i] > reference * (1 - drop)) continue;
                lowest = run.low[i];
                watch = run.watch(i).level("referenceHigh", reference).level("low", lowest)
                        .say("Referenzhoch " + Run.text(reference) + " aus " + lookback + " abgeschlossenen Kerzen vor der These fixiert.")
                        .say("Schluss " + Run.text(run.close[i]) + " liegt mindestens " + Run.text(drop * 100)
                                + " % unter dem Referenzhoch; Beobachtung beginnt.");
                watch.endsAt = deadline(run, plan, run.closedAt[i]);
            } else {
                lowest = Math.min(lowest, run.low[i]);
                watch.level("low", lowest);
                if (!recovers(run, i)) continue;
                watch.say("Kerze schließt mit " + Run.text(run.close[i]) + " über dem Hoch der Vorperiode ("
                        + Run.text(run.high[i - 1]) + ") und über ihrer Eröffnung (" + Run.text(run.open[i]) + "); Erholung bestätigt.");
                confirmLong(run, watch, i, target);
                return;
            }
        }
        run.endOnThesis(watch, run.context.asOf());
    }

    private static Instant deadline(Run run, TradePlan plan, Instant at) {
        LocalDate day = plan.versionAt(at).map(version -> version.thesis().deadline()).orElse(null);
        return day == null ? null : run.calendar.sessionEnd(day);
    }

    // ── S2: pullback inside a higher-level uptrend ──────────────

    static void trendPullback(Run run) {
        if (!run.longOnly()) return;
        if (run.spec.signalInterval() == AggregationPeriod.ONE_DAY) dailyPullback(run);
        else intradayPullback(run);
    }

    private static void intradayPullback(Run run) {
        int emaPeriod = run.whole("emaPeriod");
        int slope = run.whole("slopeDays");
        int atrPeriod = run.whole("atrPeriod");
        double multiple = run.number("atrMultiple");
        if (run.context.dailyBars().isEmpty()) {
            run.findings.add(Finding.blocking(Finding.Codes.DATA_MISSING, "Tageskerzen für den übergeordneten Trend fehlen."));
            return;
        }
        BarSeries dailySeries = run.context.dailyBars().get();
        if (dailySeries.bars().stream().anyMatch(bar -> !bar.closed())) {
            run.findings.add(Finding.info(Finding.Codes.BAR_NOT_CLOSED,
                    "Die laufende Tageskerze ist nicht abgeschlossen und wird für den Trend nicht verwendet."));
        }
        List<Candle> daily = dailySeries.until(run.context.asOf()).bars().stream().filter(Bar::closed).map(Bar::candle).toList();
        if (daily.size() < emaPeriod + slope) {
            run.tooShort("abgeschlossenen Tageskerzen", daily.size(), emaPeriod + slope);
            return;
        }
        if (run.n < atrPeriod + 1) {
            run.tooShort("abgeschlossenen Kerzen im Signalintervall", run.n, atrPeriod + 1);
            return;
        }
        double[] ema = run.indicator(IndicatorType.EMA, "value", daily, Map.of("period", (double) emaPeriod));
        LocalDate[] dailyDay = new LocalDate[daily.size()];
        for (int i = 0; i < dailyDay.length; i++) dailyDay[i] = run.calendar.dayOf(daily.get(i).time());
        double[] atr = run.atr(atrPeriod);

        Run.Watch watch = null;
        LocalDate session = null;
        double sessionHigh = Double.NaN;
        double lowest = Double.NaN;
        boolean trend = false;
        boolean used = false;
        for (int i = 0; i < run.n; i++) {
            LocalDate day = run.calendar.dayOf(run.bars.get(i).time());
            if (!day.equals(session)) {
                if (watch != null && watch.watching()) watch.end(Observation.State.EXPIRED, "Sitzungsende ohne Bestätigung; Beobachtung verworfen.");
                watch = null;
                session = day;
                sessionHigh = run.high[i];
                used = false;
                // Take the last daily bar before this session: today's close is not known during the day.
                int known = -1;
                for (int d = 0; d < dailyDay.length && dailyDay[d].isBefore(day); d++) known = d;
                trend = known >= emaPeriod - 1 + slope && !Double.isNaN(ema[known - slope])
                        && daily.get(known).close().doubleValue() > ema[known] && ema[known] > ema[known - slope];
            }
            sessionHigh = Math.max(sessionHigh, run.high[i]);
            if (watch == null) {
                if (used || !trend || !run.mayStart(i) || Double.isNaN(atr[i])) continue;
                if (sessionHigh - run.close[i] < multiple * atr[i]) continue;
                if (run.thesisBlock(run.closedAt[i]) != null) continue;
                lowest = run.low[i];
                watch = run.watch(i).level("sessionHigh", sessionHigh).level("atr", atr[i]).level("low", lowest)
                        .say("Übergeordneter Aufwärtstrend: letzter Tagesschluss über EMA" + emaPeriod + ", EMA" + emaPeriod
                                + " höher als vor " + slope + " Handelstagen.")
                        .say("Schluss " + Run.text(run.close[i]) + " liegt " + Run.text(sessionHigh - run.close[i])
                                + " unter dem Sitzungshoch " + Run.text(sessionHigh) + " (ATR " + Run.text(atr[i]) + "); Beobachtung beginnt.");
                watch.endsAt = run.calendar.sessionEnd(day);
                used = true;
            } else if (watch.watching()) {
                if (run.endOnThesis(watch, run.closedAt[i])) continue;
                lowest = Math.min(lowest, run.low[i]);
                watch.level("low", lowest);
                if (!recovers(run, i)) continue;
                watch.say("Kerze schließt mit " + Run.text(run.close[i]) + " über dem Hoch der Vorperiode und über ihrer Eröffnung; Erholung bestätigt.");
                confirmLong(run, watch, i, null);
                if (run.planId != null) return;
            }
        }
        if (watch != null && watch.watching() && watch.endsAt != null && !run.context.asOf().isBefore(watch.endsAt)) {
            watch.end(Observation.State.EXPIRED, "Sitzungsende ohne Bestätigung; Beobachtung verworfen.");
        }
    }

    private static void dailyPullback(Run run) {
        int emaPeriod = run.whole("emaPeriod");
        int slope = run.whole("slopeDays");
        int atrPeriod = run.whole("atrPeriod");
        double multiple = run.number("atrMultiple");
        int lookback = run.whole("swingLookback");
        int patience = run.whole("maxWatchBars");
        int need = Math.max(emaPeriod + slope, atrPeriod + 1);
        if (run.n < need) {
            run.tooShort("abgeschlossenen Tageskerzen", run.n, need);
            return;
        }
        double[] ema = run.indicator(IndicatorType.EMA, "value", run.bars, Map.of("period", (double) emaPeriod));
        double[] atr = run.atr(atrPeriod);
        Run.Watch watch = null;
        double lowest = Double.NaN;
        for (int i = need - 1; i < run.n; i++) {
            if (watch == null) {
                if (!run.mayStart(i) || Double.isNaN(atr[i]) || Double.isNaN(ema[i - slope])) continue;
                if (!(run.close[i] > ema[i] && ema[i] > ema[i - slope])) continue;
                double reference = Double.NEGATIVE_INFINITY;
                for (int k = Math.max(0, i - lookback + 1); k <= i; k++) reference = Math.max(reference, run.high[k]);
                if (reference - run.close[i] < multiple * atr[i]) continue;
                if (run.thesisBlock(run.closedAt[i]) != null) continue;
                lowest = run.low[i];
                watch = run.watch(i).level("referenceHigh", reference).level("atr", atr[i]).level("low", lowest)
                        .say("Aufwärtstrend auf Tagesbasis: Schluss über EMA" + emaPeriod + ", EMA" + emaPeriod + " steigt.")
                        .say("Schluss " + Run.text(run.close[i]) + " liegt " + Run.text(reference - run.close[i])
                                + " unter dem Hoch der letzten " + lookback + " Tage (ATR " + Run.text(atr[i]) + "); Beobachtung beginnt.");
            } else {
                if (run.endOnThesis(watch, run.closedAt[i])) {
                    watch = null;
                    continue;
                }
                lowest = Math.min(lowest, run.low[i]);
                watch.level("low", lowest);
                if (recovers(run, i)) {
                    watch.say("Tageskerze schließt über dem Vortageshoch und über ihrer Eröffnung; Erholung bestätigt.");
                    confirmLong(run, watch, i, null);
                    if (run.planId != null) return;
                    watch = null;
                } else if (i - watch.startIndex >= patience) {
                    watch.end(Observation.State.EXPIRED, "Keine Bestätigung innerhalb von " + patience + " Tageskerzen.");
                    watch = null;
                }
            }
        }
    }

    // ── S3: back into the Bollinger band ────────────────────────

    static void bandReversion(Run run) {
        if (!run.longOnly()) return;
        int period = run.whole("period");
        boolean filter = run.flag("useRsi");
        int rsiPeriod = run.whole("rsiPeriod");
        double rsiMax = run.number("rsiMax");
        int need = filter ? Math.max(period, rsiPeriod + 1) : period;
        if (run.n < need) {
            run.tooShort("abgeschlossenen Kerzen für das Warm-up", run.n, need);
            return;
        }
        Map<String, Double> band = Map.of("period", (double) period, "deviations", run.number("deviations"));
        double[] lower = run.indicator(IndicatorType.BOLLINGER, "lower", run.bars, band);
        double[] middle = run.indicator(IndicatorType.BOLLINGER, "middle", run.bars, band);
        double[] rsi = run.n >= rsiPeriod + 1 ? run.indicator(IndicatorType.RSI, "value", run.bars, Map.of("period", (double) rsiPeriod)) : null;
        Run.Watch watch = null;
        double lowest = Double.NaN;
        for (int i = 0; i < run.n; i++) {
            if (Double.isNaN(lower[i])) continue;
            if (watch == null) {
                if (!run.mayStart(i) || run.close[i] >= lower[i]) continue;
                double strength = rsi == null ? Double.NaN : rsi[i];
                if (filter && !(strength < rsiMax)) continue;
                if (run.thesisBlock(run.closedAt[i]) != null) continue;
                lowest = run.low[i];
                watch = run.watch(i).level("lowerBand", lower[i]).level("low", lowest).level("rsi", strength)
                        .say("Schluss " + Run.text(run.close[i]) + " unter dem unteren Bollinger-Band " + Run.text(lower[i]) + "; Beobachtung beginnt.");
                if (!Double.isNaN(strength)) {
                    watch.say("RSI(" + rsiPeriod + ") " + Run.text(strength) + (filter ? ", Filter unter " + Run.text(rsiMax) + " erfüllt." : ", Filter nicht aktiv."));
                }
            } else {
                if (run.endOnThesis(watch, run.closedAt[i])) {
                    watch = null;
                    continue;
                }
                lowest = Math.min(lowest, run.low[i]);
                watch.level("low", lowest);
                if (run.close[i] < lower[i]) continue;
                watch.level("middleBand", middle[i])
                        .say("Erster Schluss zurück im Band (" + Run.text(run.close[i]) + "); Ziel ist das Mittelband " + Run.text(middle[i]) + " zum Signalzeitpunkt.");
                watch.level("entryReference", run.close[i]);
                run.confirm(watch, StrategySignal.Type.ENTRY, Direction.LONG, OrderIntent.ENTRY, run.closedAt[i], run.close[i], middle[i]);
                if (run.planId != null) return;
                watch = null;
            }
        }
    }

    // ── S4: breakout confirmed by a retest ──────────────────────

    static void breakoutRetest(Run run) {
        if (!run.longOnly()) return;
        int atrPeriod = run.whole("atrPeriod");
        double margin = run.number("breakoutAtr");
        double tolerance = run.number("retestAtr");
        int window = run.whole("retestBars");
        int strength = run.whole("swingStrength");
        int lookback = run.whole("lookback");
        int need = Math.max(atrPeriod + 1, 2 * strength + 1) + 1;
        if (run.n < need) {
            run.tooShort("abgeschlossenen Kerzen", run.n, need);
            return;
        }
        double[] atr = run.atr(atrPeriod);
        List<SwingPoints.Swing> swings = SwingPoints.highs(run.high, strength);
        Run.Watch watch = null;
        double resistance = Double.NaN;
        double range = Double.NaN;
        boolean anyResistance = false;
        for (int i = 1; i < run.n; i++) {
            if (watch == null) {
                if (Double.isNaN(atr[i])) continue;
                double level = Double.NEGATIVE_INFINITY;
                for (SwingPoints.Swing swing : swings) {
                    if (swing.confirmedIndex() >= i) break;
                    if (swing.index() >= i - lookback) level = Math.max(level, swing.price());
                }
                if (level == Double.NEGATIVE_INFINITY) continue;
                anyResistance = true;
                double threshold = level + margin * atr[i];
                if (!run.mayStart(i) || run.close[i] <= threshold || run.close[i - 1] > threshold) continue;
                if (run.thesisBlock(run.closedAt[i]) != null) continue;
                resistance = level;
                range = atr[i];
                watch = run.watch(i).level("resistance", resistance).level("atr", range).level("breakoutClose", run.close[i])
                        .say("Widerstand " + Run.text(resistance) + " aus bestätigten Hochpunkten fixiert.")
                        .say("Schluss " + Run.text(run.close[i]) + " über Widerstand plus " + Run.text(margin) + " ATR ("
                                + Run.text(threshold) + "); ein Rücklauf wird " + window + " Kerzen lang beobachtet.");
                watch.endsAt = i + window < run.n ? run.closedAt[i + window] : null;
            } else {
                if (run.endOnThesis(watch, run.closedAt[i])) {
                    watch = null;
                    continue;
                }
                boolean touched = run.low[i] >= resistance - tolerance * range && run.low[i] <= resistance + tolerance * range;
                if (touched && run.close[i] > resistance) {
                    watch.level("retestLow", run.low[i]).level("entryReference", run.close[i])
                            .say("Rücklauf mit Tief " + Run.text(run.low[i]) + " am Niveau (±" + Run.text(tolerance)
                                    + " ATR) und Schluss " + Run.text(run.close[i]) + " wieder darüber; Ausbruch bestätigt.");
                    run.confirm(watch, StrategySignal.Type.ENTRY, Direction.LONG, OrderIntent.ENTRY, run.closedAt[i], run.close[i], null);
                    if (run.planId != null) return;
                    watch = null;
                } else if (i - watch.startIndex >= window) {
                    watch.end(Observation.State.EXPIRED, "Kein Rücklauf innerhalb von " + window + " Kerzen; ohne Rücklauf kein Signal.");
                    watch = null;
                }
            }
        }
        if (!anyResistance) {
            run.findings.add(Finding.info(StrategyCodes.NO_RESISTANCE, "Kein bestätigter Hochpunkt als Widerstand im Betrachtungszeitraum."));
        }
    }
}
