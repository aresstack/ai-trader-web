package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.domain.research.sectors.Sector;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/** One thing a share must meet to be a hit. {@link ConditionText} writes and reads it as a line of text. */
public sealed interface Condition {
    enum Relation {
        ABOVE("über"), BELOW("unter"), BETWEEN("zwischen"),
        /** Was below and is above now. */
        CROSSED_ABOVE("kreuzt nach oben"),
        CROSSED_BELOW("kreuzt nach unten"),
        /** Higher than some days ago. */
        RISING("steigt seit"), FALLING("fällt seit");

        private final String label;

        Relation(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Whether the relation needs something on its right side. */
        public boolean compares() {
            return this != RISING && this != FALLING;
        }
    }

    /**
     * @param right what the left side is compared with; ignored by RISING and FALLING
     * @param upper the upper end of BETWEEN, otherwise null
     * @param days  for a crossing: within how many trading days it happened; for RISING and FALLING: against how many
     *              trading days ago
     */
    record Comparison(Operand left, Relation relation, Operand right, Operand upper, int days) implements Condition {
        public Comparison {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(relation, "relation");
            if (relation.compares()) Objects.requireNonNull(right, "right");
            if (relation == Relation.BETWEEN) Objects.requireNonNull(upper, "upper");
            days = Math.max(1, Math.min(days, StockFacts.YEAR));
        }

        public static Comparison above(Operand left, Operand right) {
            return new Comparison(left, Relation.ABOVE, right, null, 1);
        }

        public static Comparison below(Operand left, Operand right) {
            return new Comparison(left, Relation.BELOW, right, null, 1);
        }

        public static Comparison between(Operand left, double lower, double upper) {
            return new Comparison(left, Relation.BETWEEN, Operand.of(lower), Operand.of(upper), 1);
        }

        public static Comparison rising(Operand left, int days) {
            return new Comparison(left, Relation.RISING, null, null, days);
        }
    }

    /**
     * A chart or candle pattern was completed.
     *
     * @param kinds     any of these; empty for every kind
     * @param direction only patterns that read this way; null for any
     * @param days      within how many trading days, the newest one included
     */
    record PatternSeen(Set<PatternKind> kinds, PatternDirection direction, int days) implements Condition {
        public PatternSeen {
            kinds = kinds == null || kinds.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(kinds));
            days = Math.max(1, Math.min(days, StockFacts.QUARTER));
        }
    }

    /**
     * The share belongs to one of these sectors or works in one of these industries.
     *
     * @param industries the industries' names as in {@code StockSectors}
     */
    record InSector(Set<Sector> sectors, Set<String> industries) implements Condition {
        public InSector {
            sectors = sectors == null || sectors.isEmpty() ? Set.of() : Collections.unmodifiableSet(EnumSet.copyOf(sectors));
            industries = industries == null ? Set.of() : Set.copyOf(industries);
            if (sectors.isEmpty() && industries.isEmpty()) throw new IllegalArgumentException("Eine Branche fehlt.");
        }
    }
}
