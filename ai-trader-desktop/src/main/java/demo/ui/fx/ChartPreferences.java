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
    private static final String TRADE_ORDERS = "chartTradeOrders";
    private static final String TRADE_POSITIONS = "chartTradePositions";
    private static final String TRADE_EXECUTIONS = "chartTradeExecutions";

    private ChartPreferences() {
    }

    /** Unit, column mode, order and colours of the index contributions, as the pane writes them. */
    static String contributionOptions() {
        return node().get("chartContributionOptions", "");
    }

    /** The user's own colours of the industries, as "name=#rrggbb;…"; empty for the standard colours. */
    static String industryColours() {
        return node().get("chartIndustryColours", "");
    }

    static void setIndustryColours(String value) {
        node().put("chartIndustryColours", value == null ? "" : value);
    }

    static void setContributionOptions(String value) {
        node().put("chartContributionOptions", value);
    }

    /** Whether the area under the price (volume, indicator panes) is folded away; shared by all charts. */
    static boolean lowerCollapsed() {
        return node().getBoolean("chartLowerCollapsed", false);
    }

    static void setLowerCollapsed(boolean value) {
        node().putBoolean("chartLowerCollapsed", value);
    }

    static ChartRange range() {
        return read(ChartRange.class, RANGE, ChartRange.DEFAULT);
    }

    static void setRange(ChartRange value) {
        node().put(RANGE, value.name());
    }

    static AggregationPeriod period() {
        return read(AggregationPeriod.class, PERIOD, ChartRange.DEFAULT_PERIOD);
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

    /** Own orders, entry price and executions in the chart; all shown until switched off. */
    static com.aresstack.aitrader.application.chart.TradeLayers tradeLayers() {
        return new com.aresstack.aitrader.application.chart.TradeLayers(node().getBoolean(TRADE_ORDERS, true),
                node().getBoolean(TRADE_POSITIONS, true), node().getBoolean(TRADE_EXECUTIONS, true));
    }

    static void setTradeLayers(com.aresstack.aitrader.application.chart.TradeLayers value) {
        node().putBoolean(TRADE_ORDERS, value.orders());
        node().putBoolean(TRADE_POSITIONS, value.positions());
        node().putBoolean(TRADE_EXECUTIONS, value.executions());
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
