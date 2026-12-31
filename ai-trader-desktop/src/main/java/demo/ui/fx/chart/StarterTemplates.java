package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.chart.template.ChartTemplate;
import com.aresstack.aitrader.application.chart.template.ChartTemplate.Part;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.ChartRange;
import com.aresstack.aitrader.domain.trader.TraderProfile.Horizon;

import java.util.EnumSet;
import java.util.List;
import java.util.stream.Stream;

/**
 * The chart templates everybody begins with: one for each length of time a purchase may last, under the names "Mein Handel"
 * uses. They are ordinary templates; the user may change or delete them.
 */
public final class StarterTemplates {
    private StarterTemplates() {
    }

    public static List<ChartTemplate> all() {
        return List.of(
                template(Horizon.DAY, ChartRange.TODAY, AggregationPeriod.ONE_MINUTE, average(IndicatorType.EMA, 9), average(IndicatorType.EMA, 20)),
                template(Horizon.DAYS, ChartRange.FIVE_DAYS, AggregationPeriod.FIFTEEN_MINUTES, average(IndicatorType.EMA, 20),
                        average(IndicatorType.EMA, 50), IndicatorSpec.of(IndicatorType.RSI)),
                template(Horizon.WEEKS, ChartRange.SIX_MONTHS, AggregationPeriod.ONE_DAY, average(IndicatorType.SMA, 20),
                        average(IndicatorType.SMA, 50), IndicatorSpec.of(IndicatorType.RSI)),
                template(Horizon.MONTHS, ChartRange.FIVE_YEARS, AggregationPeriod.ONE_DAY, average(IndicatorType.SMA, 50), average(IndicatorType.SMA, 200)));
    }

    private static IndicatorSpec average(IndicatorType type, int days) {
        return IndicatorSpec.of(type).with("period", days);
    }

    private static ChartTemplate template(Horizon horizon, ChartRange range, AggregationPeriod period, IndicatorSpec... indicators) {
        return new ChartTemplate("start-" + horizon.name().toLowerCase(java.util.Locale.ROOT), horizon.label(), EnumSet.allOf(Part.class),
                ChartSettings.defaults().withRange(range).withPeriod(period).withOverlays(Stream.of(indicators).map(IndicatorSpec::toOverlay).toList()));
    }
}
