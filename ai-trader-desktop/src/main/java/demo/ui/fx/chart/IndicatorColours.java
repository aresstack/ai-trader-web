package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorResult;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import javafx.scene.paint.Color;

import java.util.List;

/**
 * Fixed, theme-independent colours per indicator line. A second instance of the same type is
 * hue-shifted so two moving averages stay distinguishable.
 */
final class IndicatorColours {
    private IndicatorColours() {
    }

    static Color of(IndicatorType type, String key, int instance) {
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
            case OBV -> Color.web("#26C6DA");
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
