package com.aresstack.aitrader.analysis.indicator;

import java.util.List;
import java.util.Optional;

/**
 * Computed lines of one indicator for one candle list.
 *
 * @param warmUp number of leading bars without a reliable value; their samples are {@code NaN}
 */
public record IndicatorResult(IndicatorSpec spec, List<IndicatorLine> lines, int warmUp) {
    public IndicatorResult {
        lines = List.copyOf(lines);
    }

    public IndicatorPlacement placement() {
        return spec.type().placement();
    }

    public Optional<IndicatorLine> line(String key) {
        return lines.stream().filter(line -> line.key().equals(key)).findFirst();
    }

    /** Last reliable value of the primary line, for screeners and the assistant. */
    public Optional<Double> latest(String key) {
        return line(key).flatMap(line -> {
            for (int i = line.length() - 1; i >= 0; i--) {
                if (!Double.isNaN(line.at(i))) return Optional.of(line.at(i));
            }
            return Optional.empty();
        });
    }
}
