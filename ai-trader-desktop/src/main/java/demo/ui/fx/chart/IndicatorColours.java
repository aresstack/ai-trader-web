package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * Fixed, theme-independent colours per indicator line. A second instance of the same type is
 * hue-shifted so two moving averages stay distinguishable.
 */
public final class IndicatorColours {
    private IndicatorColours() {
    }

    public static Color of(IndicatorType type, String key, int instance) {
        Color base = switch (type) {
            case SMA -> Color.web("#F5B700");
            case EMA -> Color.web("#26C6DA");
            case BOLLINGER -> Color.web("#9B6BFF");
            case SUPERTREND -> key.equals("down") ? Color.web("#E06464") : Color.web("#35B88A");
            case RSI -> Color.web("#4A90E2");
            case MACD -> switch (key) {
                case "signal" -> Color.web("#F5B700");
                case "histogram" -> Color.web("#35B88A");
                default -> Color.web("#4A90E2");
            };
            case ATR -> Color.web("#F5B700");
            case ADX -> switch (key) {
                case "plusDi" -> Color.web("#35B88A");
                case "minusDi" -> Color.web("#E06464");
                default -> Color.web("#9B6BFF");
            };
            case VOLUME -> Color.web("#8A93A6");
            case OBV -> Color.web("#26C6DA");
            case WMA -> Color.web("#FF8A3D");
            case ENVELOPES -> Color.web("#5C9DFF");
            case HIGHEST -> Color.web("#35B88A");
            case LOWEST -> Color.web("#E06464");
            case PARABOLIC_SAR -> Color.web("#E040FB");
            case WEIGHTED_CLOSE -> Color.web("#B0BEC5");
            case STOCHASTIC_FAST, STOCHASTIC_SLOW -> key.equals("d") ? Color.web("#F5B700") : Color.web("#4A90E2");
            case CCI -> Color.web("#26C6DA");
            case AROON -> key.equals("down") ? Color.web("#E06464") : Color.web("#35B88A");
            case MOMENTUM -> Color.web("#9B6BFF");
            case ROC -> Color.web("#F5B700");
            case WILLIAMS_R -> Color.web("#FF8A3D");
            case DMI -> switch (key) {
                case "plusDi" -> Color.web("#35B88A");
                case "minusDi" -> Color.web("#E06464");
                default -> Color.web("#4A90E2");
            };
            case STANDARD_DEVIATION -> Color.web("#9B6BFF");
            case HISTORICAL_VOLATILITY -> Color.web("#F5B700");
            case ACCUMULATION_DISTRIBUTION -> Color.web("#26C6DA");
            case AD_OSCILLATOR -> Color.web("#4A90E2");
            case PIVOT_POINTS -> switch (key) {
                case "r1", "r2" -> Color.web("#E06464");
                case "s1", "s2" -> Color.web("#35B88A");
                default -> Color.web("#F5B700");
            };
            case TREND_DETECTION -> switch (key) {
                case "td" -> Color.web("#F5B700");
                case "flag" -> Color.web("#9B6BFF");
                default -> Color.web("#4A90E2");
            };
            case FUND_REVENUE -> Color.web("#4A90E2");
            case FUND_NET_INCOME -> Color.web("#F5B700");
            case FUND_EPS -> Color.web("#35B88A");
            case FUND_DIVIDEND -> Color.web("#9B6BFF");
            case FUND_DIVIDEND_YIELD -> Color.web("#E040FB");
            case FUND_PE -> Color.web("#26C6DA");
            case FUND_PB -> Color.web("#FF8A3D");
            case FUND_PS -> Color.web("#5C9DFF");
            case FUND_EQUITY_RATIO -> Color.web("#7FB069");
            case FUND_CASH_FLOW -> Color.web("#E07A5F");
            case TRADERS_DYNAMIC -> switch (key) {
                case "price" -> Color.web("#35B88A");
                case "signal" -> Color.web("#E06464");
                case "middle" -> Color.web("#F5B700");
                default -> Color.web("#4A90E2");
            };
        };
        return instance == 0 ? base : base.deriveColor(45.0 * instance, 1, 1, 1);
    }

    /** Position of this result among results of the same type, for the hue shift. */
    static int instance(List<IndicatorResult> results, IndicatorResult result) {
        int seen = 0;
        for (IndicatorResult candidate : results) {
            if (candidate == result) return seen;
            if (candidate.spec().type() == result.spec().type()) seen++;
        }
        return seen;
    }
}
