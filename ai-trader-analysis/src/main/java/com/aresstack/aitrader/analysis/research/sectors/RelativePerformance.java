package com.aresstack.aitrader.analysis.research.sectors;

import com.aresstack.aitrader.domain.research.sectors.PeriodReturn;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * Relative performance: a return minus a reference return, in percentage points. Only returns
 * over the same session, the same window, the same basis and the same currency are compared;
 * otherwise the result names the reason instead of a number. The difference describes, it does
 * not explain: no cause and no recommendation follows from it.
 */
public final class RelativePerformance {
    private RelativePerformance() {
    }

    /** Either the gap in percentage points or the reason why there is none. */
    public sealed interface Comparison {
        /** {@code value} is in percentage points, positive when the subject is ahead of the reference. */
        record Gap(BigDecimal value) implements Comparison {
            public Gap {
                Objects.requireNonNull(value, "value");
            }
        }

        record Unavailable(String reason) implements Comparison { }

        default Optional<BigDecimal> points() {
            return this instanceof Gap gap ? Optional.of(gap.value()) : Optional.empty();
        }

        default String reason() {
            return this instanceof Unavailable unavailable ? unavailable.reason() : "";
        }
    }

    /** Subject return minus reference return when both are comparable. */
    public static Comparison compare(PeriodReturn subject, PeriodReturn reference) {
        if (subject == null) return new Comparison.Unavailable("Rendite fehlt");
        if (reference == null) return new Comparison.Unavailable("Vergleichsrendite fehlt");
        Optional<String> obstacle = obstacle(subject, reference);
        if (obstacle.isPresent()) return new Comparison.Unavailable(obstacle.get());
        return new Comparison.Gap(subject.percent().subtract(reference.percent()));
    }

    /** Why two returns cannot be compared; empty when they can. */
    public static Optional<String> obstacle(PeriodReturn a, PeriodReturn b) {
        if (a.session() == null || b.session() == null) return Optional.of("Sitzung unbekannt");
        if (!a.session().equals(b.session())) {
            return Optional.of("Verschiedene Sitzungen (" + a.session() + " und " + b.session() + ")");
        }
        if (!Objects.equals(a.from(), b.from())) return Optional.of("Zeitfenster nicht identisch");
        if (a.basis() != b.basis()) return Optional.of("Verschiedene Renditebasis (" + a.basis().label() + " und " + b.basis().label() + ")");
        if (!Objects.equals(a.currency(), b.currency())) {
            return Optional.of("Währungen nicht vergleichbar (" + text(a.currency()) + " und " + text(b.currency()) + ")");
        }
        return Optional.empty();
    }

    private static String text(String currency) {
        return currency == null ? "unbekannt" : currency;
    }
}
