package demo.ui.fx.chart;

import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Compute evenly spaced, human readable price ticks. */
final class AxisTicks {
    private static final double[] NICE_STEPS = {1, 2, 2.5, 5, 10};

    private final List<Double> values;
    private final double step;

    private AxisTicks(List<Double> values, double step) {
        this.values = values;
        this.step = step;
    }

    static AxisTicks between(double minimum, double maximum, int targetCount) {
        if (!(maximum > minimum) || targetCount < 1) return new AxisTicks(List.of(), 0);
        double step = niceStep((maximum - minimum) / targetCount);
        List<Double> values = new ArrayList<>();
        double start = Math.ceil(minimum / step) * step;
        for (double value = start; value <= maximum + step * 1e-9; value += step) {
            values.add(Math.abs(value) < step * 1e-9 ? 0 : value);
        }
        return new AxisTicks(List.copyOf(values), step);
    }

    static double niceStep(double rawStep) {
        double magnitude = Math.pow(10, Math.floor(Math.log10(rawStep)));
        for (double candidate : NICE_STEPS) {
            if (candidate * magnitude >= rawStep) return candidate * magnitude;
        }
        return 10 * magnitude;
    }

    List<Double> values() {
        return values;
    }

    double step() {
        return step;
    }

    /** Return the number of decimals needed to distinguish adjacent ticks. */
    int decimals() {
        if (step <= 0) return 2;
        return Math.max(0, BigDecimal.valueOf(step).stripTrailingZeros().scale());
    }

    static DecimalFormat priceFormat(int decimals) {
        DecimalFormat format = new DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        format.setMinimumFractionDigits(decimals);
        format.setMaximumFractionDigits(decimals);
        return format;
    }

    static String compactVolume(double volume) {
        DecimalFormat format = new DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        if (volume >= 1e9) return format.format(volume / 1e9) + " Mrd";
        if (volume >= 1e6) return format.format(volume / 1e6) + " Mio";
        if (volume >= 1e3) return format.format(volume / 1e3) + " Tsd";
        return format.format(volume);
    }
}
