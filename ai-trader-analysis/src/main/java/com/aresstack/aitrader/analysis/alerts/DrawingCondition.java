package com.aresstack.aitrader.analysis.alerts;

import com.aresstack.aitrader.domain.AggregationPeriod;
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
import com.aresstack.aitrader.domain.alerts.conditions.Mark;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition.Side;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The price comes to a line the user has drawn into the chart. The line is looked up at every look, so the alarm
 * follows when it is moved, and waits when it is deleted.
 *
 * @param line  {@link DrawnLines.Line#reference()}
 * @param daily whether it was drawn into candles of a day. Between two candles a line is straight, and a night is as
 *              long as a minute, so it runs a little differently in every chart; the alarm keeps to the user's
 */
public record DrawingCondition(String line, Side side, boolean daily, DrawnLines lines, Clock clock) implements AlertCondition {
    public static final String KIND = "drawing";
    private static final String SHAPE = "shape", WENT = "went";

    public DrawingCondition {
        Objects.requireNonNull(line, "line");
        Objects.requireNonNull(side, "side");
        if (line.isBlank()) throw new IllegalArgumentException("Bitte eine Linie wählen.");
    }

    private Optional<DrawnLines.Line> drawn() {
        return lines.find(line);
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("side", side.value());
        settings.put("line", line);
        if (!daily) settings.put(AlertBars.NAME, "intraday");
        return settings;
    }

    @Override public String text(Alert alert) {
        DrawnLines.Line found = drawn().orElse(null);
        String name = found == null ? "gezeichnete Linie" : found.name();
        String at = found == null || !found.level() ? "" : found.price(List.of(), null).map(price -> " bei " + AlertText.price(price, alert.currency())).orElse("");
        return (side == Side.REACHED ? "berührt " : side.word() + " ") + name + at;
    }

    /**
     * Candles that reach back to where the line begins. Fine ones are kept only for some days; until then the line
     * runs as in the chart it was drawn into.
     */
    private AlertBars bars(DrawnLines.Line found) {
        Duration age = Duration.between(found.from(), clock.instant());
        if (daily || age.compareTo(Duration.ofDays(13)) > 0) return AlertBars.DAY;
        return age.compareTo(Duration.ofDays(3)) < 0 ? AlertBars.FIVE : age.compareTo(Duration.ofDays(6)) < 0 ? AlertBars.QUARTER : AlertBars.HOUR;
    }

    @Override public Set<AlertNeed> needs() {
        DrawnLines.Line found = drawn().orElse(null);
        if (found == null || found.level()) return Set.of(AlertNeed.PRICE);
        AlertBars bars = bars(found);
        int count = bars == AlertBars.DAY ? (int) Math.min(2000, Math.max(0, Duration.between(found.from(), clock.instant()).toDays()) * 5 / 7 + 5) : 500;
        return Set.of(AlertNeed.PRICE, AlertNeed.bars(bars.period(), count));
    }

    /** Where the line runs now. */
    @Override public Optional<BigDecimal> mark(Situation now) {
        DrawnLines.Line found = drawn().orElse(null);
        if (found == null) return Optional.empty();
        if (found.level()) return found.price(List.of(), null);
        AggregationPeriod period = bars(found).period();
        return found.price(now.bars(period), period);
    }

    @Override public Optional<Distance> distance(Situation now) {
        return mark(now).flatMap(mark -> now.price().flatMap(spot -> Mark.distance(spot.price(), mark, side.way())));
    }

    @Override public String already(Situation now) {
        return mark(now).flatMap(mark -> now.price().map(spot -> Mark.already(spot.price(), mark, side.way()))).orElse("");
    }

    @Override public String missing(Alert alert) {
        return drawn().isEmpty() ? "Linie gelöscht" : "";
    }

    @Override public int went(Alert alert) {
        return alert.memory().number(WENT).map(BigDecimal::signum).orElse(0);
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        BigDecimal mark = mark(now).orElse(null);
        if (mark == null || now.price().isEmpty()) return Finding.nothing(memory);
        DrawnLines.Line found = drawn().orElseThrow();
        String before = memory.get(SHAPE).orElse(null);
        // Moved over the price, the line lies on its other side without anything having touched it.
        if (!found.shape().equals(before)) memory = Mark.forget(memory).with(SHAPE, found.shape());
        if (before == null) memory = Mark.since(memory, now.alert().createdPrice(), mark);
        BigDecimal price = now.price().get().price();
        Mark.Step step = Mark.step(memory, price, mark, side.way());
        if (!step.crossed()) return Finding.nothing(step.memory());
        String at = AlertText.price(mark, now.alert().currency());
        String word = step.up() ? "über" : "unter";
        return Finding.hit(side == Side.REACHED ? new Finding.Hit(price, DrawnLines.capital(found.name()) + " berührt (" + at + ")", "hat die " + found.name() + " bei " + at + " erreicht")
                : new Finding.Hit(price, word + " " + found.name() + " (" + at + ")", "ist " + word + " die " + found.name() + (step.up() ? " gestiegen" : " gefallen")),
                step.memory().with(WENT, step.up() ? "1" : "-1"));
    }

    /** "Gezeichnete Linie" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final DrawnLines lines;
        private final Clock clock;

        public Kind(DrawnLines lines, Clock clock) {
            this.lines = Objects.requireNonNull(lines, "lines");
            this.clock = Objects.requireNonNull(clock, "clock");
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Gezeichnete Linie";
        }

        @Override public String group() {
            return CHART;
        }

        /** A line is drawn into one chart. */
        @Override public boolean takesList() {
            return false;
        }

        /** Without a chart there is no line to choose; whoever knows one names it. */
        @Override public List<AlertField> fields() {
            return List.of(AlertField.text("line", "Linie", ""), side());
        }

        @Override public List<AlertField> fields(Instrument instrument, Listing listing) {
            List<DrawnLines.Line> drawn = lines.of(listing);
            if (drawn.isEmpty()) return fields();
            return List.of(AlertField.choice("line", "", drawn.getFirst().reference(),
                    drawn.stream().map(line -> AlertField.option(line.reference(), lines.label(line))).toArray(AlertField.Choice[]::new)), side());
        }

        private static AlertField side() {
            return AlertField.choice("side", "", Side.REACHED.value(), AlertField.option(Side.REACHED.value(), "berührt"),
                    AlertField.option(Side.ABOVE.value(), Side.ABOVE.label()), AlertField.option(Side.BELOW.value(), Side.BELOW.label()));
        }

        @Override public Optional<String> unavailable(Instrument instrument, Listing listing) {
            return lines.of(listing).isEmpty() ? Optional.of("nichts gezeichnet") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new DrawingCondition(settings.getOrDefault("line", "").strip(), Side.read(settings.getOrDefault("side", "")),
                    !"intraday".equals(settings.get(AlertBars.NAME)), lines, clock);
        }
    }
}
