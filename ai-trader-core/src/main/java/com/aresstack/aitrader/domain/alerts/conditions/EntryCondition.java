package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The price is so many percent below or above the price the user paid on average. */
public record EntryCondition(boolean below, BigDecimal percent, Entries entries) implements AlertCondition {
    public static final String KIND = "entry";
    private static final String KNOWN = "entry";

    /** What the user paid. Answers at once from what is known; empty without a position or before the depot is loaded. */
    @FunctionalInterface
    public interface Entries {
        Optional<Money> entry(Instrument instrument);
    }

    public EntryCondition {
        Objects.requireNonNull(entries, "entries");
        if (percent == null || percent.signum() < 0 || below && percent.compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new IllegalArgumentException("Der Abstand zum Einstand muss zwischen 0 und 100 % liegen.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("percent", percent.toPlainString());
        settings.put("side", below ? "below" : "above");
        return settings;
    }

    /** The depot first; the last known entry while it is not loaded. */
    private Optional<BigDecimal> entry(Alert alert) {
        Optional<Money> now = paid(alert);
        // What was paid in euros says nothing about a price in dollars.
        if (now.isPresent()) return now.filter(price -> comparable(price, alert)).map(Money::amount);
        return alert.memory().number(KNOWN);
    }

    private Optional<Money> paid(Alert alert) {
        return alert.instrument() == null ? Optional.empty() : entries.entry(alert.instrument()).filter(price -> price.amount().signum() > 0);
    }

    private static boolean comparable(Money paid, Alert alert) {
        return alert.currency().isBlank() || paid.currency().equalsIgnoreCase(alert.currency().strip());
    }

    @Override public String missing(Alert alert) {
        if (entry(alert).isPresent()) return "";
        return paid(alert).map(paid -> "Einstand in " + paid.currency() + ", Kurs in " + alert.currency()).orElse("Einstandskurs fehlt");
    }

    private BigDecimal markOf(BigDecimal entry) {
        BigDecimal share = percent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64);
        return entry.multiply(below ? BigDecimal.ONE.subtract(share) : BigDecimal.ONE.add(share)).setScale(4, RoundingMode.HALF_UP);
    }

    @Override public String text(Alert alert) {
        String at = entry(alert).map(entry -> " (" + AlertText.price(markOf(entry), alert.currency()) + ")").orElse("");
        if (percent.signum() == 0) return (below ? "unter Einstand" : "über Einstand") + at;
        return AlertText.number(percent) + " % " + (below ? "unter Einstand" : "über Einstand") + at;
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE);
    }

    @Override public Optional<BigDecimal> mark(Situation now) {
        return entry(now.alert()).map(this::markOf);
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        BigDecimal entry = entry(now.alert()).orElse(null);
        if (entry == null || now.price().isEmpty()) return Finding.nothing(memory);
        // A further purchase moves the entry and with it the mark: which side the price was on is asked anew.
        BigDecimal known = memory.number(KNOWN).orElse(null);
        if (known == null || known.compareTo(entry) != 0) memory = Mark.forget(memory).with(KNOWN, entry.toPlainString());
        BigDecimal price = now.price().get().price();
        Mark.Step step = Mark.step(memory, price, markOf(entry), below ? Mark.Way.DOWN : Mark.Way.UP);
        if (!step.crossed()) return Finding.nothing(step.memory());
        double change = price.doubleValue() / entry.doubleValue() * 100 - 100;
        String size = AlertText.percent(change) + (change < 0 ? " unter" : " über");
        return Finding.hit(new Finding.Hit(price, size + " Einstand",
                "liegt " + size + " deinem Einstandskurs von " + AlertText.price(entry, now.alert().currency())), step.memory());
    }

    /** "Abstand zum Einstand" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Entries entries;

        public Kind(Entries entries) {
            this.entries = entries;
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Abstand zum Einstand";
        }

        @Override public String group() {
            return PRICE;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.number("percent", "", "5", "%"),
                    AlertField.choice("side", "", "below", AlertField.option("below", "unter Einstand"), AlertField.option("above", "über Einstand")));
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return entries.entry(instrument).isEmpty() ? Optional.of("Von diesem Wert ist nichts im Depot.") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new EntryCondition(!"above".equals(settings.get("side")), AlertText.read(settings.get("percent"), "Der Abstand"), entries);
        }
    }
}
