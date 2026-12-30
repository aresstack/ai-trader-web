package demo.ui.fx.chart;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.text.DecimalFormat;
import java.util.List;

/**
 * Where candles and prices lie in one painted picture of a chart: everything a layer needs to
 * draw and to find what lies under the mouse. Indices are those of the series, not of the window.
 *
 * @param first       index of the first visible candle
 * @param count       number of visible candles
 * @param origin      left edge of the first visible candle's slot
 * @param priceBottom lower edge of the price area
 * @param bottom      lower edge of everything above the time axis, indicator panes and volume included
 * @param height      height of the whole chart with its time axis
 */
public record ChartPlot(List<Candle> candles, AggregationPeriod period, int first, int count, double origin, double step,
                 double left, double right, double top, double priceBottom, double bottom, double height,
                 double minimum, double maximum, DecimalFormat format, ChartColours colours) {

    /** Middle of a candle; also beyond both ends of the series. */
    public double x(int index) {
        return origin + (index - first + 0.5) * step;
    }

    public double y(double price) {
        return top + (maximum - price) / (maximum - minimum) * (priceBottom - top);
    }

    public double price(double y) {
        return maximum - (y - top) / (priceBottom - top) * (maximum - minimum);
    }

    /** The visible candle whose slot lies under {@code x}, at the edges the nearest one; -1 without candles. */
    public int indexAt(double x) {
        if (count == 0) return -1;
        return first + Math.max(0, Math.min(count - 1, (int) Math.floor((x - origin) / step)));
    }

    public int last() {
        return first + count - 1;
    }

    public boolean visible(int index) {
        return index >= first && index < first + count;
    }

    /** Inside the price area. */
    public boolean inPrices(double x, double y) {
        return x >= left && x < right && y >= top && y <= priceBottom;
    }

    public boolean dark() {
        return colours.dark();
    }

    public boolean intraday() {
        return period != AggregationPeriod.ONE_DAY;
    }

    public static double snap(double value) {
        return Math.floor(value) + 0.5;
    }
}
