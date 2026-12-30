package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;

import java.util.Objects;

/** One side of a comparison: a number of the share, a line of an indicator, or a fixed number. */
public sealed interface Operand {
    record OfMeasure(Measure measure) implements Operand {
        public OfMeasure {
            Objects.requireNonNull(measure, "measure");
        }
    }

    /** @param line the key of the indicator's line; empty for its first one */
    record OfIndicator(IndicatorSpec spec, String line) implements Operand {
        public OfIndicator {
            Objects.requireNonNull(spec, "spec");
            line = line == null ? "" : line;
        }
    }

    record Fixed(double value) implements Operand {
    }

    static Operand of(Measure measure) {
        return new OfMeasure(measure);
    }

    static Operand of(IndicatorSpec spec) {
        return new OfIndicator(spec, "");
    }

    static Operand of(double value) {
        return new Fixed(value);
    }
}
