package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.CCIIndicator;
import org.ta4j.core.indicators.ParabolicSarIndicator;
import org.ta4j.core.indicators.ROCIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.adx.ADXIndicator;
import org.ta4j.core.indicators.adx.DXIndicator;
import org.ta4j.core.indicators.adx.MinusDIIndicator;
import org.ta4j.core.indicators.adx.PlusDIIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.averages.WMAIndicator;
import org.ta4j.core.indicators.aroon.AroonDownIndicator;
import org.ta4j.core.indicators.aroon.AroonUpIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsLowerIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsMiddleIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsUpperIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
import org.ta4j.core.indicators.helpers.HighPriceIndicator;
import org.ta4j.core.indicators.helpers.HighestValueIndicator;
import org.ta4j.core.indicators.helpers.LowPriceIndicator;
import org.ta4j.core.indicators.helpers.LowestValueIndicator;
import org.ta4j.core.indicators.statistics.StandardDeviationIndicator;
import org.ta4j.core.indicators.supertrend.SuperTrendIndicator;
import org.ta4j.core.indicators.volume.OnBalanceVolumeIndicator;
import org.ta4j.core.num.DoubleNumFactory;
import org.ta4j.core.num.Num;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link IndicatorEngine} on top of Ta4j 0.18. The library stays inside this class: candles go
 * in, plain double arrays come out. Warm-up bars reported by the library are blanked to NaN so
 * no unreliable value reaches a chart or a screener.
 */
public final class Ta4jIndicatorEngine implements IndicatorEngine {
    @Override public IndicatorResult compute(IndicatorSpec spec, List<Candle> candles) {
        return compute(spec, candles, IndicatorContext.NONE);
    }

    @Override public IndicatorResult compute(IndicatorSpec spec, List<Candle> candles, IndicatorContext context) {
        if (candles == null || candles.isEmpty()) return new IndicatorResult(spec, List.of(), 0);
        if (spec.type().fundamental()) {
            IndicatorContext given = context == null ? IndicatorContext.NONE : context;
            return new IndicatorResult(spec, FundamentalIndicators.lines(spec.type(), candles, given.fundamentals(), given.zone()), 0);
        }
        BarSeries series = series(candles);
        ClosePriceIndicator close = new ClosePriceIndicator(series);
        List<IndicatorLine> lines = new ArrayList<>();
        int unstable;
        switch (spec.type()) {
            case SMA -> {
                SMAIndicator sma = new SMAIndicator(close, spec.intValue("period"));
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), sma, unstable, IndicatorLine.Style.LINE));
            }
            case EMA -> {
                EMAIndicator ema = new EMAIndicator(close, spec.intValue("period"));
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), ema, unstable, IndicatorLine.Style.LINE));
            }
            case BOLLINGER -> {
                int period = spec.intValue("period");
                BollingerBandsMiddleIndicator middle = new BollingerBandsMiddleIndicator(new SMAIndicator(close, period));
                StandardDeviationIndicator deviation = new StandardDeviationIndicator(close, period);
                Num k = series.numFactory().numOf(spec.value("deviations"));
                unstable = period - 1;
                lines.add(line("upper", "Oberes Band", new BollingerBandsUpperIndicator(middle, deviation, k), unstable, IndicatorLine.Style.BAND));
                lines.add(line("middle", "Mitte", middle, unstable, IndicatorLine.Style.DASHED));
                lines.add(line("lower", "Unteres Band", new BollingerBandsLowerIndicator(middle, deviation, k), unstable, IndicatorLine.Style.BAND));
            }
            case SUPERTREND -> {
                SuperTrendIndicator supertrend = new SuperTrendIndicator(series, spec.intValue("period"), spec.value("multiplier"));
                unstable = spec.intValue("period");
                double[] values = values(supertrend, unstable);
                double[] up = new double[values.length];
                double[] down = new double[values.length];
                Arrays.fill(up, Double.NaN);
                Arrays.fill(down, Double.NaN);
                for (int i = 0; i < values.length; i++) {
                    if (Double.isNaN(values[i])) continue;
                    boolean rising = candles.get(i).close().doubleValue() >= values[i];
                    if (rising) up[i] = values[i];
                    else down[i] = values[i];
                    // Repeat the switch point on both lines so the trend change has no gap.
                    if (i > 0 && !Double.isNaN(values[i - 1])) {
                        boolean previousRising = candles.get(i - 1).close().doubleValue() >= values[i - 1];
                        if (previousRising != rising) {
                            if (rising) down[i] = values[i];
                            else up[i] = values[i];
                        }
                    }
                }
                lines.add(new IndicatorLine("up", "Aufwärtstrend", up, IndicatorLine.Style.LINE));
                lines.add(new IndicatorLine("down", "Abwärtstrend", down, IndicatorLine.Style.LINE));
            }
            case RSI -> {
                RSIIndicator rsi = new RSIIndicator(close, spec.intValue("period"));
                unstable = spec.intValue("period");
                lines.add(line("value", spec.label(), rsi, unstable, IndicatorLine.Style.LINE));
            }
            case MACD -> {
                MACDIndicator macd = new MACDIndicator(close, spec.intValue("fast"), spec.intValue("slow"));
                int signal = spec.intValue("signal");
                unstable = spec.intValue("slow") + signal - 1;
                lines.add(line("macd", "MACD", macd, unstable, IndicatorLine.Style.LINE));
                lines.add(line("signal", "Signal", macd.getSignalLine(signal), unstable, IndicatorLine.Style.DASHED));
                lines.add(line("histogram", "Histogramm", macd.getHistogram(signal), unstable, IndicatorLine.Style.HISTOGRAM));
            }
            case ATR -> {
                ATRIndicator atr = new ATRIndicator(series, spec.intValue("period"));
                unstable = spec.intValue("period");
                lines.add(line("value", spec.label(), atr, unstable, IndicatorLine.Style.LINE));
            }
            case ADX -> {
                int period = spec.intValue("period");
                unstable = 2 * period - 1;
                lines.add(line("adx", "ADX", new ADXIndicator(series, period), unstable, IndicatorLine.Style.LINE));
                lines.add(line("plusDi", "+DI", new PlusDIIndicator(series, period), period, IndicatorLine.Style.DASHED));
                lines.add(line("minusDi", "-DI", new MinusDIIndicator(series, period), period, IndicatorLine.Style.DASHED));
            }
            case VOLUME -> {
                unstable = 0;
                double[] volumes = new double[candles.size()];
                for (int i = 0; i < volumes.length; i++) volumes[i] = candles.get(i).volume().doubleValue();
                lines.add(new IndicatorLine("value", "Volumen", volumes, IndicatorLine.Style.HISTOGRAM));
            }
            case OBV -> {
                unstable = 0;
                lines.add(line("value", "OBV", new OnBalanceVolumeIndicator(series), 0, IndicatorLine.Style.LINE));
            }
            case WMA -> {
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), new WMAIndicator(close, spec.intValue("period")), unstable, IndicatorLine.Style.LINE));
            }
            case ENVELOPES -> {
                unstable = spec.warmUp() - 1;
                double[] middle = values(new SMAIndicator(close, spec.intValue("period")), unstable);
                double factor = spec.value("percent") / 100;
                double[] upper = new double[middle.length];
                double[] lower = new double[middle.length];
                for (int i = 0; i < middle.length; i++) {
                    upper[i] = middle[i] * (1 + factor);
                    lower[i] = middle[i] * (1 - factor);
                }
                lines.add(new IndicatorLine("upper", "Obere Hüllkurve", upper, IndicatorLine.Style.BAND));
                lines.add(new IndicatorLine("middle", "Mitte", middle, IndicatorLine.Style.DASHED));
                lines.add(new IndicatorLine("lower", "Untere Hüllkurve", lower, IndicatorLine.Style.BAND));
            }
            case HIGHEST -> {
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), new HighestValueIndicator(new HighPriceIndicator(series), spec.intValue("period")),
                        unstable, IndicatorLine.Style.DASHED));
            }
            case LOWEST -> {
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), new LowestValueIndicator(new LowPriceIndicator(series), spec.intValue("period")),
                        unstable, IndicatorLine.Style.DASHED));
            }
            case PARABOLIC_SAR -> {
                unstable = spec.warmUp() - 1;
                Num step = series.numFactory().numOf(spec.value("step"));
                Num maximum = series.numFactory().numOf(Math.max(spec.value("step"), spec.value("maximum")));
                lines.add(line("value", spec.label(), new ParabolicSarIndicator(series, step, maximum, step), unstable,
                        IndicatorLine.Style.DOTS));
            }
            case WEIGHTED_CLOSE -> {
                unstable = 0;
                lines.add(new IndicatorLine("value", spec.label(),
                        IndicatorMath.weightedClose(highs(candles), lows(candles), closes(candles), spec.value("weight")),
                        IndicatorLine.Style.LINE));
            }
            case STOCHASTIC_FAST, STOCHASTIC_SLOW -> {
                int period = spec.intValue("period");
                int smoothing = spec.type() == IndicatorType.STOCHASTIC_SLOW ? spec.intValue("smoothing") : 1;
                double[] k = IndicatorMath.stochasticK(highs(candles), lows(candles), closes(candles), period);
                if (smoothing > 1) k = IndicatorMath.sma(k, smoothing);
                double[] d = IndicatorMath.sma(k, spec.intValue("signal"));
                unstable = spec.warmUp() - 1;
                lines.add(new IndicatorLine("k", "%K", k, IndicatorLine.Style.LINE));
                lines.add(new IndicatorLine("d", "%D", d, IndicatorLine.Style.DASHED));
            }
            case CCI -> {
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), new CCIIndicator(series, spec.intValue("period")), unstable, IndicatorLine.Style.LINE));
            }
            case AROON -> {
                int period = spec.intValue("period");
                unstable = spec.warmUp() - 1;
                lines.add(line("up", "Aroon Up", new AroonUpIndicator(series, period), unstable, IndicatorLine.Style.LINE));
                lines.add(line("down", "Aroon Down", new AroonDownIndicator(series, period), unstable, IndicatorLine.Style.LINE));
            }
            case MOMENTUM -> {
                unstable = spec.warmUp() - 1;
                lines.add(new IndicatorLine("value", spec.label(), IndicatorMath.momentum(closes(candles), spec.intValue("period")),
                        IndicatorLine.Style.LINE));
            }
            case ROC -> {
                unstable = spec.warmUp() - 1;
                lines.add(line("value", spec.label(), new ROCIndicator(close, spec.intValue("period")), unstable, IndicatorLine.Style.HISTOGRAM));
            }
            case WILLIAMS_R -> {
                unstable = spec.warmUp() - 1;
                double[] k = IndicatorMath.stochasticK(highs(candles), lows(candles), closes(candles), spec.intValue("period"));
                for (int i = 0; i < k.length; i++) k[i] -= 100;
                lines.add(new IndicatorLine("value", "%R", k, IndicatorLine.Style.LINE));
            }
            case DMI -> {
                int period = spec.intValue("period");
                unstable = spec.warmUp() - 1;
                lines.add(line("dx", "DX", new DXIndicator(series, period), unstable, IndicatorLine.Style.LINE));
                lines.add(line("plusDi", "+DI", new PlusDIIndicator(series, period), period, IndicatorLine.Style.DASHED));
                lines.add(line("minusDi", "-DI", new MinusDIIndicator(series, period), period, IndicatorLine.Style.DASHED));
            }
            case STANDARD_DEVIATION -> {
                unstable = spec.warmUp() - 1;
                double[] deviation = values(new StandardDeviationIndicator(close, spec.intValue("period")), unstable);
                double factor = spec.value("deviations");
                for (int i = 0; i < deviation.length; i++) deviation[i] *= factor;
                lines.add(new IndicatorLine("value", spec.label(), deviation, IndicatorLine.Style.LINE));
            }
            case HISTORICAL_VOLATILITY -> {
                unstable = spec.warmUp() - 1;
                lines.add(new IndicatorLine("value", spec.label(),
                        IndicatorMath.historicalVolatility(closes(candles), spec.intValue("period")), IndicatorLine.Style.LINE));
            }
            case ACCUMULATION_DISTRIBUTION -> {
                unstable = 0;
                lines.add(new IndicatorLine("value", "A/D", IndicatorMath.accumulationDistribution(highs(candles), lows(candles),
                        closes(candles), volumes(candles)), IndicatorLine.Style.LINE));
            }
            case AD_OSCILLATOR -> {
                unstable = 0;
                lines.add(new IndicatorLine("value", "ADO", IndicatorMath.adOscillator(opens(candles), highs(candles), lows(candles),
                        closes(candles)), IndicatorLine.Style.LINE));
            }
            case PIVOT_POINTS -> {
                unstable = 0;
                IndicatorContext given = context == null ? IndicatorContext.NONE : context;
                PivotPoints.Levels levels = PivotPoints.of(candles, given.dailyCandles(), given.zone());
                lines.add(new IndicatorLine("pivot", "P", levels.pivot(), IndicatorLine.Style.STEP));
                lines.add(new IndicatorLine("r1", "R1", levels.resistance1(), IndicatorLine.Style.STEP));
                lines.add(new IndicatorLine("s1", "S1", levels.support1(), IndicatorLine.Style.STEP));
                lines.add(new IndicatorLine("r2", "R2", levels.resistance2(), IndicatorLine.Style.STEP));
                lines.add(new IndicatorLine("s2", "S2", levels.support2(), IndicatorLine.Style.STEP));
            }
            case TREND_DETECTION -> {
                unstable = spec.warmUp() - 1;
                double[][] trend = IndicatorMath.trendDetection(closes(candles), spec.intValue("period"));
                lines.add(new IndicatorLine("tdi", "TDI", trend[0], IndicatorLine.Style.LINE));
                lines.add(new IndicatorLine("td", "TD", trend[1], IndicatorLine.Style.DASHED));
                lines.add(new IndicatorLine("flag", "Markierung", trend[2], IndicatorLine.Style.STEP));
            }
            case TRADERS_DYNAMIC -> {
                int rsiPeriod = spec.intValue("rsi");
                int band = spec.intValue("band");
                unstable = spec.warmUp() - 1;
                double[] rsi = values(new RSIIndicator(close, rsiPeriod), rsiPeriod);
                double[] middle = IndicatorMath.sma(rsi, band);
                double[] deviation = IndicatorMath.deviation(rsi, band);
                double factor = spec.value("deviations");
                double[] upper = new double[rsi.length];
                double[] lower = new double[rsi.length];
                for (int i = 0; i < rsi.length; i++) {
                    upper[i] = middle[i] + factor * deviation[i];
                    lower[i] = middle[i] - factor * deviation[i];
                }
                lines.add(new IndicatorLine("price", "Kurslinie", IndicatorMath.sma(rsi, spec.intValue("price")), IndicatorLine.Style.LINE));
                lines.add(new IndicatorLine("signal", "Signallinie", IndicatorMath.sma(rsi, spec.intValue("signal")), IndicatorLine.Style.LINE));
                lines.add(new IndicatorLine("upper", "Oberes Band", upper, IndicatorLine.Style.BAND));
                lines.add(new IndicatorLine("middle", "Marktbasis", middle, IndicatorLine.Style.DASHED));
                lines.add(new IndicatorLine("lower", "Unteres Band", lower, IndicatorLine.Style.BAND));
            }
            default -> throw new IllegalArgumentException("Unsupported indicator " + spec.type());
        }
        return new IndicatorResult(spec, lines, Math.max(0, Math.min(unstable, candles.size())));
    }

    /** Candles become bars; the bar period is taken from the candle spacing. */
    static BarSeries series(List<Candle> candles) {
        BarSeries series = new BaseBarSeriesBuilder().withName("candles")
                .withNumFactory(DoubleNumFactory.getInstance()).build();
        Duration period = candles.size() > 1
                ? Duration.between(candles.get(0).time(), candles.get(1).time()) : Duration.ofMinutes(1);
        if (period.isZero() || period.isNegative()) period = Duration.ofMinutes(1);
        Instant previousEnd = null;
        for (Candle candle : candles) {
            Instant end = candle.time().plus(period);
            // The library insists on strictly increasing end times; nudge duplicates forward.
            if (previousEnd != null && !end.isAfter(previousEnd)) end = previousEnd.plusMillis(1);
            series.barBuilder().timePeriod(period).endTime(end)
                    .openPrice(candle.open()).highPrice(candle.high()).lowPrice(candle.low())
                    .closePrice(candle.close()).volume(candle.volume()).add();
            previousEnd = end;
        }
        return series;
    }

    private static IndicatorLine line(String key, String label, Indicator<Num> indicator, int unstable, IndicatorLine.Style style) {
        return new IndicatorLine(key, label, values(indicator, unstable), style);
    }

    private static double[] values(Indicator<Num> indicator, int unstable) {
        int count = indicator.getBarSeries().getBarCount();
        double[] values = new double[count];
        for (int i = 0; i < count; i++) {
            if (i < unstable) {
                values[i] = Double.NaN;
                continue;
            }
            Num value = indicator.getValue(i);
            double number = value == null || value.isNaN() ? Double.NaN : value.doubleValue();
            // A division by a zero range (CCI on a flat stretch) must not reach the scale.
            values[i] = Double.isInfinite(number) ? Double.NaN : number;
        }
        return values;
    }

    private static double[] opens(List<Candle> candles) {
        return candles.stream().mapToDouble(candle -> candle.open().doubleValue()).toArray();
    }

    private static double[] highs(List<Candle> candles) {
        return candles.stream().mapToDouble(candle -> candle.high().doubleValue()).toArray();
    }

    private static double[] lows(List<Candle> candles) {
        return candles.stream().mapToDouble(candle -> candle.low().doubleValue()).toArray();
    }

    private static double[] closes(List<Candle> candles) {
        return candles.stream().mapToDouble(candle -> candle.close().doubleValue()).toArray();
    }

    private static double[] volumes(List<Candle> candles) {
        return candles.stream().mapToDouble(candle -> candle.volume().doubleValue()).toArray();
    }
}
