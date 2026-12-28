package demo.ui.fx.chart;

import java.util.Arrays;

/**
 * The top of the volume axis. Normally it is the largest volume in view. A single figure far
 * beyond all others would flatten every other bar to nothing: an index delivers its whole day's
 * volume as the size of its closing price, a thousand times a minute's volume. Such a figure is
 * left out of the scale; its bar is drawn to the top of the pane and marked as cut off, and the
 * candle's header still names its true volume.
 */
final class VolumeScale {
    /** Fewer bars than this say nothing about what is ordinary. */
    private static final int ENOUGH = 20;
    /**
     * Beyond this many times the 98th percentile a volume is no longer part of the picture. An
     * auction, even a closing auction with a third of a day's turnover, stays well below it.
     */
    private static final double FAR_BEYOND = 100;

    private VolumeScale() { }

    /** @return the volume at the top of the axis; 0 when there is no volume at all */
    static double maximum(double[] volumes) {
        double[] sorted = Arrays.stream(volumes).filter(value -> value > 0).sorted().toArray();
        if (sorted.length == 0) return 0;
        double largest = sorted[sorted.length - 1];
        if (sorted.length < ENOUGH) return largest;
        double ordinary = sorted[(int) Math.ceil(sorted.length * 0.98) - 1];
        double limit = ordinary * FAR_BEYOND;
        if (largest <= limit) return largest;
        int index = sorted.length - 1;
        while (index > 0 && sorted[index] > limit) index--;
        return sorted[index];
    }
}
