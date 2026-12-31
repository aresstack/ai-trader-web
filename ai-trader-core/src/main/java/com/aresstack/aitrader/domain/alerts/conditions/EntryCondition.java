package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.Instrument;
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
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The price is so many percent below or above the price the user paid on average. */
public record EntryCondition(boolean below, BigDecimal percent, Entries entries) implements AlertCondition {
    public static final String KIND = "entry";
    /** What was paid as last known, and its currency when that is not the one of the price. */
    private static final String KNOWN = "entry", PAID_IN = "paidIn";

    /** What the user paid. Answers at once from what is known; empty without a position or before the depot is loaded. */
    @FunctionalInterface
    public interface Entries {
        /** In the currency of the depot. */
        Optional<Money> entry(Instrument instrument);

        /** What was paid, in another currency at today's exchange rate; empty without one. */
        default Optional<Money> in(Money paid, String currency) {
            return Optional.empty();
        }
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
        settings.put("percent", AlertText.plain(percent));
        settings.put("side", below ? "below" : "above");
        return settings;
    }

    /** What was paid, in the currency of the price: what was paid in euros says nothing about a price in dollars. */
    private Optional<BigDecimal> entry(Alert alert) {
        Optional<Money> paid = paid(alert);
        if (paid.isEmpty()) return Optional.empty();
        return comparable(paid.get(), alert) ? paid.map(Money::amount) : entries.in(paid.get(), alert.currency()).map(Money::amount);
    }

    /** What was paid, in the currency of the depot: the depot first; the last known entry while it is not loaded. */
    private Optional<Money> paid(Alert alert) {
        Optional<Money> held = alert.instrument() == null ? Optional.empty() : entries.entry(alert.instrument()).filter(price -> price.amount().signum() > 0);
        String without = alert.currency().isBlank() ? "XXX" : alert.currency();
        return held.or(() -> alert.memory().number(KNOWN).map(known -> new Money(known, alert.memory().get(PAID_IN).orElse(without))));
    }

    private static boolean comparable(Money paid, Alert alert) {
        return alert.currency().isBlank() || CurrencyUnit.same(paid.currency(), alert.currency()) || paid.currency().equals(alert.currency().strip());
    }

    @Override public String missing(Alert alert) {
        if (entry(alert).isPresent()) return "";
        return paid(alert).map(paid -> "Einstand in " + paid.currency() + ", Kurs in " + alert.currency()).orElse("Einstandskurs fehlt");
    }

    private BigDecimal markOf(BigDecimal entry) {
        BigDecimal share = percent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64);
        return AlertText.rounded(entry.multiply(below ? BigDecimal.ONE.subtract(share) : BigDecimal.ONE.add(share)));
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

    private Mark.Way way() {
        return below ? Mark.Way.DOWN : Mark.Way.UP;
    }

    @Override public Optional<Distance> distance(Situation now) {
        return mark(now).flatMap(mark -> now.price().flatMap(spot -> Mark.distance(spot.price(), mark, way())));
    }

    @Override public String already(Situation now) {
        return mark(now).flatMap(mark -> now.price().map(spot -> Mark.already(spot.price(), mark, way()))).orElse("");
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        BigDecimal entry = entry(now.alert()).orElse(null);
        if (entry == null || now.price().isEmpty()) return Finding.nothing(memory);
        // A further purchase moves the entry and with it the mark: which side the price was on is asked anew. An exchange
        // rate moves the mark all the time; if that counted as well, no price would ever be seen to cross it.
        Money paid = paid(now.alert()).orElseThrow();
        boolean converted = !comparable(paid, now.alert());
        BigDecimal known = memory.number(KNOWN).orElse(null);
        if (known == null || known.compareTo(paid.amount()) != 0) {
            memory = Mark.forget(memory).with(KNOWN, paid.amount().toPlainString()).with(PAID_IN, converted ? paid.currency() : null);
        }
        BigDecimal price = now.price().get().price();
        Mark.Step step = Mark.step(memory, price, markOf(entry), way());
        if (!step.crossed()) return Finding.nothing(step.memory());
        double change = price.doubleValue() / entry.doubleValue() * 100 - 100;
        String size = AlertText.percent(change) + (change < 0 ? " unter" : " über");
        return Finding.hit(new Finding.Hit(price, size + " Einstand",
                "liegt " + size + " deinem Einstandskurs von " + AlertText.price(entry, now.alert().currency())
                        + (converted ? " (" + AlertText.price(paid.amount(), paid.currency()) + ")" : "")), step.memory());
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
            return entries.entry(instrument).isEmpty() ? Optional.of("nichts im Depot") : Optional.empty();
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new EntryCondition(!"above".equals(settings.get("side")), AlertText.read(settings.get("percent"), "Der Abstand"), entries);
        }
    }
}
