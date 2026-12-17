package demo.ui.fx;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.ChartStyle;

import java.util.prefs.Preferences;

/** Remember the last chart range, interval and appearance between sessions. */
final class ChartPreferences {
    private static final String RANGE = "chartRange";
    private static final String PERIOD = "chartPeriod";
    private static final String STYLE = "chartStyle";
    private static final String VOLUME = "chartVolume";

    private ChartPreferences() {
    }

    static ChartRange range() {
        return read(ChartRange.class, RANGE, ChartRange.FIVE_DAYS);
    }

    static void setRange(ChartRange value) {
        node().put(RANGE, value.name());
    }

    static AggregationPeriod period() {
        return read(AggregationPeriod.class, PERIOD, AggregationPeriod.FIVE_MINUTES);
    }

    static void setPeriod(AggregationPeriod value) {
        node().put(PERIOD, value.name());
    }

    static ChartStyle style() {
        return read(ChartStyle.class, STYLE, ChartStyle.CANDLESTICK);
    }

    static void setStyle(ChartStyle value) {
        node().put(STYLE, value.name());
    }

    static boolean showVolume() {
        return node().getBoolean(VOLUME, true);
    }

    static void setShowVolume(boolean value) {
        node().putBoolean(VOLUME, value);
    }

    private static <E extends Enum<E>> E read(Class<E> type, String key, E fallback) {
        try {
            return Enum.valueOf(type, node().get(key, fallback.name()));
        } catch (IllegalArgumentException unknown) {
            return fallback;
        }
    }

    private static Preferences node() {
        return Preferences.userNodeForPackage(ChartPreferences.class);
    }
}
