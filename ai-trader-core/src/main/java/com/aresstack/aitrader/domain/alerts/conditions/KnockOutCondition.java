package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The underlying comes close to the barrier at which a knock-out product expires. The alarm belongs to the
 * product, the price it follows is the underlying's; the barrier is asked for every time, because issuers move
 * it from day to day.
 */
public record KnockOutCondition(BigDecimal percent, Barriers barriers) implements AlertCondition {
    public static final String KIND = "knock_out";

    /**
     * @param underlying venue whose price decides
     * @param name       the underlying's name
     * @param level      the barrier, in the underlying's currency
     * @param lower      true when the product is lost once the underlying falls to it (a long product)
     */
    public record Barrier(Listing underlying, String name, BigDecimal level, boolean lower) {
    }

    /** The barriers of products. Answers at once; empty while one is being looked up or when there is none. */
    @FunctionalInterface
    public interface Barriers {
        Optional<Barrier> barrier(Instrument product);
    }

    public KnockOutCondition {
        Objects.requireNonNull(barriers, "barriers");
        if (percent == null || percent.signum() <= 0 || percent.compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new IllegalArgumentException("Der Abstand zum Knock-out muss zwischen 0 und 100 % liegen.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("percent", AlertText.plain(percent));
    }

    private Optional<Barrier> barrier(Alert alert) {
        return alert.instrument() == null ? Optional.empty() : barriers.barrier(alert.instrument());
    }

    @Override public String text(Alert alert) {
        String at = barrier(alert).map(barrier -> " (" + AlertText.price(barrier.level(), barrier.underlying() == null ? "" : barrier.underlying().currency())
                + ")").orElse("");
        return AlertText.number(percent) + " % vor dem Knock-out" + at;
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE);
    }

    @Override public Listing follows(Alert alert) {
        return barrier(alert).map(Barrier::underlying).orElse(null);
    }

    @Override public String missing(Alert alert) {
        Optional<Barrier> barrier = barrier(alert);
        return barrier.isEmpty() ? "Knock-out-Schwelle wird gesucht" : barrier.get().underlying() == null ? "Kurs des Basiswerts wird gesucht" : "";
    }

    /** The underlying's price at which it is so close. */
    @Override public Optional<BigDecimal> mark(Situation now) {
        return barrier(now.alert()).map(this::markOf);
    }

    private BigDecimal markOf(Barrier barrier) {
        // So many percent of the underlying's price at that moment, as the distance to the barrier is usually given.
        BigDecimal share = percent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64);
        return AlertText.rounded(barrier.level().divide(barrier.lower() ? BigDecimal.ONE.subtract(share) : BigDecimal.ONE.add(share), MathContext.DECIMAL64));
    }

    private static double way(Barrier barrier, BigDecimal price) {
        double way = (price.doubleValue() - barrier.level().doubleValue()) / price.doubleValue() * 100;
        return barrier.lower() ? way : -way;
    }

    @Override public Optional<Distance> distance(Situation now) {
        return barrier(now.alert()).flatMap(barrier -> now.price().flatMap(spot -> {
            double way = way(barrier, spot.price());
            // Until the alarm, like with every other mark; once it is as close as that, only the knock-out counts.
            if (way > percent.doubleValue()) return Distance.of(spot.price(), markOf(barrier));
            return Optional.of(new Distance(0, way <= 0 ? "Knock-out erreicht" : AlertText.percent(way) + " bis Knock-out"));
        }));
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        Barrier barrier = barrier(now.alert()).orElse(null);
        if (barrier == null || now.price().isEmpty()) return Finding.nothing(memory);
        BigDecimal price = now.price().get().price();
        // A moved barrier is a new mark; the price may stand on the other side of it without having moved at all.
        BigDecimal known = memory.number("barrier").orElse(null);
        BigDecimal mark = markOf(barrier);
        Mark.Way way = barrier.lower() ? Mark.Way.DOWN : Mark.Way.UP;
        memory = memory.with("barrier", barrier.level().toPlainString());
        // Close to it from the start is worth telling here, unlike with a mark of one's own choice.
        if (known == null) memory = Mark.fresh(memory, way);
        Mark.Step step = Mark.step(memory, price, mark, way);
        if (!step.crossed()) return Finding.nothing(step.memory());
        double left = way(barrier, price);
        if (left <= 0) {
            return Finding.hit(new Finding.Hit(price, "Knock-out erreicht", "hat seine Knock-out-Schwelle erreicht",
                    barrier.name() + " " + AlertText.price(price, barrier.underlying().currency())), step.memory());
        }
        return Finding.hit(new Finding.Hit(price, "nur noch " + AlertText.percent(left) + " bis Knock-out",
                "ist nur noch " + AlertText.percent(left) + " vom Knock-out entfernt",
                barrier.name() + " " + AlertText.price(price, barrier.underlying().currency()) + ", Schwelle "
                        + AlertText.price(barrier.level(), barrier.underlying().currency())), step.memory());
    }

    /** "Abstand zum Knock-out" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Barriers barriers;

        public Kind(Barriers barriers) {
            this.barriers = barriers;
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Abstand zum Knock-out";
        }

        @Override public String group() {
            return ORDERS;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.number("percent", "", "3", "% davor"));
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return barriers.barrier(instrument).isEmpty() ? Optional.of("keine Knock-out-Schwelle") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new KnockOutCondition(AlertText.readPositive(settings.get("percent"), "Der Abstand"), barriers);
        }
    }
}
