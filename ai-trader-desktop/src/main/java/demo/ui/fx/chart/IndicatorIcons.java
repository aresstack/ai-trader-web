package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.indicator.IndicatorType;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The drawn symbol of an indicator, one SVG file per {@link IndicatorType}:
 * {@code indicators/<id>.svg} next to this class, in the same simple format as the pattern
 * symbols (see {@link PatternIcons}). An indicator without a file has no icon; its box in the
 * chart's legend then shows the short name instead.
 */
public final class IndicatorIcons {
    private static final Map<IndicatorType, Optional<PatternIcons.Icon>> CACHE = new ConcurrentHashMap<>();

    private IndicatorIcons() {
    }

    /** The icon of an indicator, if a file for it is there and readable. */
    public static Optional<PatternIcons.Icon> of(IndicatorType type) {
        return CACHE.computeIfAbsent(type, IndicatorIcons::load);
    }

    private static Optional<PatternIcons.Icon> load(IndicatorType type) {
        try (InputStream in = IndicatorIcons.class.getResourceAsStream("indicators/" + type.id() + ".svg")) {
            if (in == null) return Optional.empty();
            return PatternIcons.parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException failure) {
            System.getLogger("demo.ui.fx.chart.indicators").log(System.Logger.Level.WARNING, "Indicator icon unreadable: " + type.id(), failure);
            return Optional.empty();
        }
    }
}
