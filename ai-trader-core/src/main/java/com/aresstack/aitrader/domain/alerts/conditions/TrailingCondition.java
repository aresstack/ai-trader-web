package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The price has come down so many percent from its highest point since the alarm was set; the mark follows it up. */
public record TrailingCondition(BigDecimal percent) implements AlertCondition {
    public static final String KIND = "trailing";
    private static final String HIGH = "high";

    public TrailingCondition {
        if (percent == null || percent.signum() <= 0 || percent.compareTo(BigDecimal.valueOf(100)) >= 0) {
            throw new IllegalArgumentException("Der Abstand muss zwischen 0 und 100 % liegen.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("percent", AlertText.plain(percent));
    }

    @Override public String text(Alert alert) {
        BigDecimal high = alert.memory().number(HIGH).orElse(alert.createdPrice());
        String text = AlertText.number(percent) + " % unter dem Hoch";
        return high == null ? text : text + " (" + AlertText.price(high, alert.currency()) + ")";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE);
    }

    private BigDecimal below(BigDecimal high) {
        return AlertText.rounded(high.multiply(BigDecimal.ONE.subtract(percent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64))));
    }

    @Override public Optional<BigDecimal> mark(Situation now) {
        return now.memory().number(HIGH).or(() -> Optional.ofNullable(now.alert().createdPrice())).map(this::below);
    }

    /** It goes off on the way down, however much higher than at first the price still is. */
    @Override public int went(Alert alert) {
        return -1;
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        if (now.price().isEmpty()) return Finding.nothing(memory);
        BigDecimal price = now.price().get().price();
        BigDecimal high = memory.number(HIGH).or(() -> Optional.ofNullable(now.alert().createdPrice())).orElse(price);
        if (price.compareTo(high) >= 0) return Finding.nothing(memory.with(HIGH, price.toPlainString()));
        memory = memory.with(HIGH, high.toPlainString());
        if (price.compareTo(below(high)) > 0) return Finding.nothing(memory);
        // An alarm for every time begins anew from here; one that is done goes on naming the high it fell from.
        AlertMemory after = now.alert().repeating() ? memory.with(HIGH, price.toPlainString()) : memory;
        return Finding.hit(new Finding.Hit(price, AlertText.number(percent) + " % unter dem Hoch",
                "ist " + AlertText.percent(price.doubleValue() / high.doubleValue() * 100 - 100) + " unter sein Hoch von "
                        + AlertText.price(high, now.alert().currency()) + " gefallen"), after);
    }

    /** "Nachgezogen vom Hoch" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Rückgang vom Hoch";
        }

        @Override public String group() {
            return PRICE;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.number("percent", "", "5", "%"));
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new TrailingCondition(AlertText.readPositive(settings.get("percent"), "Der Abstand"));
        }
    }
}
