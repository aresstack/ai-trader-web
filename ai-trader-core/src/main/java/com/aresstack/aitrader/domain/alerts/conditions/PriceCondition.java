package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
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
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * The price comes to a mark: from below, from above, or from wherever it is.
 *
 * @param atClose counts only what the day closes at
 */
public record PriceCondition(Side side, BigDecimal price, boolean atClose) implements AlertCondition {
    public static final String KIND = "price";

    /** From which side the price has to come. */
    public enum Side {
        ABOVE("above", "steigt über", "über"), BELOW("below", "fällt unter", "unter"), REACHED("reached", "erreicht", "bei");

        final String value;
        final String label;
        final String word;

        Side(String value, String label, String word) {
            this.value = value;
            this.label = label;
            this.word = word;
        }

        public String value() {
            return value;
        }

        /** As a verb between name and price: "fällt unter". */
        public String label() {
            return label;
        }

        /** Before a price: "unter" 98,00 €. */
        public String word() {
            return word;
        }

        /** From a setting; whatever says nothing about a side means either one. */
        public static Side read(String text) {
            for (Side side : values()) if (side.value.equalsIgnoreCase(text)) return side;
            return REACHED;
        }

        public Mark.Way way() {
            return this == ABOVE ? Mark.Way.UP : this == BELOW ? Mark.Way.DOWN : Mark.Way.EITHER;
        }
    }

    public PriceCondition {
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(price, "price");
        if (price.signum() <= 0) throw new IllegalArgumentException("Der Kurs muss größer als null sein.");
    }

    public static PriceCondition above(BigDecimal price) {
        return new PriceCondition(Side.ABOVE, price, false);
    }

    public static PriceCondition below(BigDecimal price) {
        return new PriceCondition(Side.BELOW, price, false);
    }

    /** The way to the mark follows from where the price is now: "unter" for a mark below it, "über" for one above. */
    public static PriceCondition towards(BigDecimal price, BigDecimal now) {
        int way = now == null ? 0 : price.compareTo(now);
        return new PriceCondition(way > 0 ? Side.ABOVE : way < 0 ? Side.BELOW : Side.REACHED, price, false);
    }

    public PriceCondition closing() {
        return new PriceCondition(side, price, true);
    }

    /** At a close it counts wherever the price was before; anywhere else it has to come back first. */
    @Override public String already(Situation now) {
        return atClose ? "" : now.price().map(spot -> Mark.already(spot.price(), price, side.way())).orElse("");
    }

    @Override public Optional<Distance> distance(Situation now) {
        return now.price().flatMap(spot -> atClose ? Distance.of(spot.price(), price) : Mark.distance(spot.price(), price, side.way()));
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("side", side.value);
        settings.put("price", AlertText.plain(price));
        if (atClose) settings.put("when", "close");
        return settings;
    }

    @Override public String text(Alert alert) {
        String text = side.word + " " + AlertText.price(price, alert.currency());
        return atClose ? text + " zum Tagesschluss" : text;
    }

    @Override public Set<AlertNeed> needs() {
        return atClose ? Set.of(AlertNeed.PRICE, AlertNeed.bars(AggregationPeriod.ONE_DAY, 2)) : Set.of(AlertNeed.PRICE);
    }

    @Override public Optional<BigDecimal> mark(Situation now) {
        return Optional.of(price);
    }

    /** Dragged over the price, the mark lies on its other side: an alarm for falling prices becomes one for rising ones. */
    @Override public Optional<AlertCondition> moved(BigDecimal newPrice, BigDecimal now) {
        Side turned = side;
        if (side != Side.REACHED && now != null && newPrice.compareTo(now) != 0) {
            turned = newPrice.compareTo(now) > 0 ? Side.ABOVE : Side.BELOW;
        }
        return Optional.of(new PriceCondition(turned, newPrice, atClose));
    }

    @Override public boolean movable() {
        return true;
    }

    @Override public Finding check(Situation now) {
        if (atClose) return checkClose(now);
        if (now.price().isEmpty()) return Finding.nothing(now.memory());
        BigDecimal current = now.price().get().price();
        Mark.Step step = Mark.step(Mark.since(now.memory(), now.alert().createdPrice(), price), current, price, side.way());
        return step.crossed() ? Finding.hit(hit(current, now.alert(), step.memory()), step.memory()) : Finding.nothing(step.memory());
    }

    private Finding.Hit hit(BigDecimal current, Alert alert, AlertMemory memory) {
        String mark = AlertText.price(price, alert.currency());
        int where = current.compareTo(price);
        if (where == 0) return new Finding.Hit(current, "bei " + mark, "hat " + mark + " erreicht");
        return where < 0 ? new Finding.Hit(current, "unter " + mark, "ist unter " + mark + " gefallen")
                : new Finding.Hit(current, "über " + mark, "ist über " + mark + " gestiegen");
    }

    /** Every finished day is looked at once. A close beyond the mark counts also when the day before was there already. */
    private Finding checkClose(Situation now) {
        List<Candle> days = now.bars(AggregationPeriod.ONE_DAY);
        AlertMemory memory = now.memory();
        if (days.isEmpty()) return Finding.nothing(memory);
        int last = days.size() - (now.running(AggregationPeriod.ONE_DAY) ? 2 : 1);
        Instant looked = memory.get("closed").map(Instant::parse).orElse(null);
        // What had closed when the alarm was set does not count; the first look only remembers it.
        if (looked == null) return Finding.nothing(memory.with("closed", (last < 0 ? Instant.EPOCH : days.get(last).time()).toString()));
        if (last < 0 || !days.get(last).time().isAfter(looked)) return Finding.nothing(memory);
        Candle day = days.get(last);
        memory = memory.with("closed", day.time().toString());
        int where = day.close().compareTo(price);
        boolean above = where > 0, there = side == Side.REACHED ? where != 0 && crossed(days, last) : above == (side == Side.ABOVE) && where != 0;
        boolean before = memory.get("beyond").isPresent();
        memory = memory.with("beyond", there ? "1" : null);
        if (!there || before) return Finding.nothing(memory);
        String mark = AlertText.price(price, now.alert().currency());
        return Finding.hit(new Finding.Hit(day.close(), (above ? "schließt über " : "schließt unter ") + mark,
                "hat " + (above ? "über " : "unter ") + mark + " geschlossen"), memory);
    }

    private boolean crossed(List<Candle> days, int last) {
        return last > 0 && days.get(last - 1).close().compareTo(price) != days.get(last).close().compareTo(price);
    }

    /** "Kurs" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Kurs";
        }

        @Override public String group() {
            return PRICE;
        }

        /** One price for a whole list means nothing. */
        @Override public boolean takesList() {
            return false;
        }

        @Override public List<AlertField> fields() {
            return List.of(
                    AlertField.choice("side", "", Side.REACHED.value, AlertField.option(Side.REACHED.value, Side.REACHED.label),
                            AlertField.option(Side.ABOVE.value, Side.ABOVE.label), AlertField.option(Side.BELOW.value, Side.BELOW.label)),
                    AlertField.price("price", "Kurs"),
                    AlertField.choice("when", "", "now", AlertField.option("now", "sofort"), AlertField.option("close", "zum Tagesschluss")));
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new PriceCondition(Side.read(settings.getOrDefault("side", "")),
                    AlertText.readPositive(settings.get("price"), "Der Kurs"), "close".equals(settings.get("when")));
        }
    }
}
