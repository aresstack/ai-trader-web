package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;
import org.ta4j.core.BarSeries;
import org.ta4j.core.BaseBarSeriesBuilder;
import org.ta4j.core.Indicator;
import org.ta4j.core.indicators.ATRIndicator;
import org.ta4j.core.indicators.MACDIndicator;
import org.ta4j.core.indicators.RSIIndicator;
import org.ta4j.core.indicators.adx.ADXIndicator;
import org.ta4j.core.indicators.adx.MinusDIIndicator;
import org.ta4j.core.indicators.adx.PlusDIIndicator;
import org.ta4j.core.indicators.averages.EMAIndicator;
import org.ta4j.core.indicators.averages.SMAIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsLowerIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsMiddleIndicator;
import org.ta4j.core.indicators.bollinger.BollingerBandsUpperIndicator;
import org.ta4j.core.indicators.helpers.ClosePriceIndicator;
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
        if (candles == null || candles.isEmpty()) return new IndicatorResult(spec, List.of(), 0);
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
            case OBV -> {
                unstable = 0;
                lines.add(line("value", "OBV", new OnBalanceVolumeIndicator(series), 0, IndicatorLine.Style.LINE));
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
            values[i] = value == null || value.isNaN() ? Double.NaN : value.doubleValue();
        }
        return values;
    }
}
