package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.AggregationPeriod;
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
import com.aresstack.aitrader.domain.alerts.Spot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The price has moved by so many percent: against yesterday's close, or against the price at which the alarm
 * was set.
 */
public record ChangeCondition(Since since, Direction direction, BigDecimal percent) implements AlertCondition {
    public static final String KIND = "change";

    public enum Since {
        TODAY("today", "heute"), SET("set", "seit dem Setzen");

        final String value;
        final String label;

        Since(String value, String label) {
            this.value = value;
            this.label = label;
        }
    }

    public enum Direction {
        DOWN("down", "im Minus"), UP("up", "im Plus"), ANY("any", "Bewegung");

        final String value;
        final String label;

        Direction(String value, String label) {
            this.value = value;
            this.label = label;
        }
    }

    public ChangeCondition {
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(percent, "percent");
        if (percent.signum() <= 0) throw new IllegalArgumentException("Die Prozentzahl muss größer als null sein.");
        if (direction != Direction.UP && percent.compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new IllegalArgumentException("Um 100 % oder mehr kann ein Kurs nicht fallen.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("percent", AlertText.plain(percent));
        settings.put("direction", direction.value);
        settings.put("since", since.value);
        return settings;
    }

    @Override public String text(Alert alert) {
        String size = AlertText.number(percent) + " %";
        String text = switch (direction) {
            case DOWN -> "−" + size;
            case UP -> "+" + size;
            case ANY -> "±" + size;
        };
        return since == Since.TODAY ? text + " heute" : alert.createdPrice() == null ? text + " seit dem Setzen"
                : text + " seit " + AlertText.price(alert.createdPrice(), alert.currency());
    }

    @Override public Set<AlertNeed> needs() {
        return since == Since.TODAY ? Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, 2)) : Set.of(AlertNeed.PRICE);
    }

    private Optional<BigDecimal> reference(Situation now) {
        return since == Since.SET ? Optional.ofNullable(now.alert().createdPrice()) : now.previousClose();
    }

    private BigDecimal markOf(BigDecimal reference, boolean up) {
        BigDecimal share = percent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64);
        return AlertText.rounded(reference.multiply(up ? BigDecimal.ONE.add(share) : BigDecimal.ONE.subtract(share)));
    }

    /** With "either way" the nearer one of the two marks. */
    @Override public Optional<BigDecimal> mark(Situation now) {
        BigDecimal reference = reference(now).orElse(null);
        if (reference == null || reference.signum() <= 0) return Optional.empty();
        if (direction != Direction.ANY) return Optional.of(markOf(reference, direction == Direction.UP));
        if (now.price().isEmpty()) return Optional.empty();
        return Optional.of(markOf(reference, now.price().get().price().compareTo(reference) >= 0));
    }

    /** With "either way" that of the nearer mark. */
    private Optional<Mark.Way> way(Situation now) {
        if (direction != Direction.ANY) return Optional.of(direction == Direction.UP ? Mark.Way.UP : Mark.Way.DOWN);
        return reference(now).flatMap(reference -> now.price().map(spot -> spot.price().compareTo(reference) >= 0 ? Mark.Way.UP : Mark.Way.DOWN));
    }

    /** Whether it has told this move, and the price has not made up for enough of it to tell it again. */
    private boolean told(Situation now, Mark.Way way) {
        return (since == Since.SET || now.memory().get("day").filter(now.day().toString()::equals).isPresent())
                && now.memory().get(way == Mark.Way.UP ? "up" : "down").filter(Mark.DONE::equals).isPresent();
    }

    @Override public Optional<Distance> distance(Situation now) {
        Mark.Way way = way(now).orElse(null);
        Optional<Distance> left = way == null ? Optional.empty() : mark(now).flatMap(mark -> now.price().flatMap(spot -> Mark.distance(spot.price(), mark, way)));
        return left.map(there -> told(now, way) ? new Distance(there.percent(), Mark.TOLD) : there);
    }

    @Override public String already(Situation now) {
        Mark.Way way = way(now).orElse(null);
        if (way == null) return "";
        if (told(now, way)) return "Das ist schon gemeldet. Es zählt wieder, sobald der Kurs ein Stück zurück ist.";
        return mark(now).flatMap(mark -> now.price().map(spot -> Mark.already(spot.price(), mark, way))).orElse("");
    }

    @Override public Finding check(Situation now) {
        Spot spot = now.price().orElse(null);
        BigDecimal reference = reference(now).orElse(null);
        AlertMemory memory = now.memory();
        if (spot == null || reference == null || reference.signum() <= 0) return Finding.nothing(memory);
        if (since == Since.TODAY) {
            // Every day starts at zero. Only the day the alarm was set on goes on from where the price stood then.
            String today = now.day().toString();
            String known = memory.get("day").orElse(null);
            if (!today.equals(known)) {
                boolean setToday = known == null && today.equals(now.alert().created().atZone(now.zone()).toLocalDate().toString());
                memory = memory.with("day", today).with("down", null).with("up", null);
                if (!setToday) memory = memory.with("down", "above").with("up", "below");
            }
        }
        boolean down = false, up = false;
        if (direction != Direction.UP) {
            Mark.Step step = step(memory, "down", spot.price(), reference, Mark.Way.DOWN);
            down = step.crossed();
            memory = step.memory().with("down", step.memory().get("side").orElse(null)).with("side", null);
        }
        if (direction != Direction.DOWN) {
            Mark.Step step = step(memory, "up", spot.price(), reference, Mark.Way.UP);
            up = step.crossed();
            memory = step.memory().with("up", step.memory().get("side").orElse(null)).with("side", null);
        }
        if (!down && !up) return Finding.nothing(memory);
        double change = spot.changeSince(reference).map(BigDecimal::doubleValue).orElse(0d);
        String size = AlertText.percent(change), verb = change < 0 ? " gefallen" : " gestiegen";
        return Finding.hit(since == Since.TODAY
                ? new Finding.Hit(spot.price(), "heute " + AlertText.signedPercent(change), "ist heute um " + size + verb)
                : new Finding.Hit(spot.price(), AlertText.signedPercent(change) + " seit dem Setzen",
                        "ist seit dem Setzen des Alarms um " + size + verb), memory);
    }

    /**
     * An alarm for every time counts again once a quarter of the move is made up for: a share that fell by 5 % and swings
     * there all day has told the user everything with the first notice.
     */
    private Mark.Step step(AlertMemory memory, String side, BigDecimal price, BigDecimal reference, Mark.Way way) {
        BigDecimal mark = markOf(reference, way == Mark.Way.UP);
        double away = Math.max(mark.doubleValue() * Mark.AWAY, Math.abs(reference.subtract(mark).doubleValue()) / 4);
        return Mark.step(memory.with("side", memory.get(side).orElse(null)), price, mark, way, away);
    }

    /** "Veränderung" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Veränderung";
        }

        @Override public String group() {
            return PRICE;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.number("percent", "", "5", "%"),
                    AlertField.choice("direction", "", Direction.DOWN.value, options(Direction.values())),
                    AlertField.choice("since", "", Since.TODAY.value, options(Since.values())));
        }

        private static AlertField.Choice[] options(Direction[] values) {
            return Arrays.stream(values).map(value -> AlertField.option(value.value, value.label)).toArray(AlertField.Choice[]::new);
        }

        private static AlertField.Choice[] options(Since[] values) {
            return Arrays.stream(values).map(value -> AlertField.option(value.value, value.label)).toArray(AlertField.Choice[]::new);
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            Since since = "set".equals(settings.get("since")) ? Since.SET : Since.TODAY;
            String way = settings.getOrDefault("direction", "");
            Direction direction = way.equals("up") ? Direction.UP : way.equals("any") ? Direction.ANY : Direction.DOWN;
            return new ChangeCondition(since, direction, AlertText.readPositive(settings.get("percent"), "Die Prozentzahl"));
        }
    }
}
