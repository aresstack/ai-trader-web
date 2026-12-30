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

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/** The price comes close to an open order of the user; every order is reported once. */
public record NearOrderCondition(BigDecimal percent, Orders orders) implements AlertCondition {
    public static final String KIND = "order_near";

    /** The user's open orders on a security. Answers at once from what is known. */
    @FunctionalInterface
    public interface Orders {
        List<Order> open(Instrument instrument);
    }

    /**
     * @param text what it is, e.g. "Kauf-Limit"
     */
    public record Order(String id, BigDecimal price, String text) {
    }

    public NearOrderCondition {
        Objects.requireNonNull(orders, "orders");
        if (percent == null || percent.signum() <= 0 || percent.compareTo(BigDecimal.valueOf(50)) > 0) {
            throw new IllegalArgumentException("Der Abstand zur Order muss zwischen 0 und 50 % liegen.");
        }
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of("percent", AlertText.plain(percent));
    }

    @Override public String text(Alert alert) {
        return AlertText.number(percent) + " % vor einer offenen Order";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.PRICE);
    }

    @Override public String missing(Alert alert) {
        return alert.instrument() == null || orders.open(alert.instrument()).isEmpty() ? "keine offene Order" : "";
    }

    private Optional<Order> nearest(Situation now) {
        if (now.alert().instrument() == null || now.price().isEmpty()) return Optional.empty();
        double price = now.price().get().price().doubleValue();
        return orders.open(now.alert().instrument()).stream().filter(order -> order.price() != null && order.price().signum() > 0)
                .min(Comparator.comparingDouble(order -> Math.abs(order.price().doubleValue() / price - 1)));
    }

    /** Where the price has to come to: a little on this side of the nearest order. */
    @Override public Optional<BigDecimal> mark(Situation now) {
        return nearest(now).map(order -> {
            BigDecimal share = percent.divide(BigDecimal.valueOf(100), MathContext.DECIMAL64);
            boolean under = order.price().compareTo(now.price().orElseThrow().price()) < 0;
            return AlertText.rounded(order.price().multiply(under ? BigDecimal.ONE.add(share) : BigDecimal.ONE.subtract(share)));
        });
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        Order order = nearest(now).orElse(null);
        if (order == null) return Finding.nothing(memory);
        BigDecimal price = now.price().orElseThrow().price();
        double way = Math.abs(order.price().doubleValue() / price.doubleValue() - 1) * 100;
        if (way > percent.doubleValue() || memory.handled(order.id())) return Finding.nothing(memory);
        String mark = AlertText.price(order.price(), now.alert().currency());
        return Finding.hit(new Finding.Hit(price, "nahe an deiner Order",
                "ist nur noch " + AlertText.percent(way) + " von deiner Order bei " + mark + " entfernt", order.text()),
                memory.handledNow(List.of(order.id())));
    }

    /** "Nahe an einer offenen Order" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Orders orders;

        public Kind(Orders orders) {
            this.orders = orders;
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Nahe an einer offenen Order";
        }

        @Override public String group() {
            return ORDERS;
        }

        /** It is about the orders there are, whatever their securities. */
        @Override public boolean takesList() {
            return false;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.number("percent", "", "1", "% davor"));
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return orders.open(instrument).isEmpty() ? Optional.of("keine offene Order") : Optional.empty();
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new NearOrderCondition(AlertText.readPositive(settings.get("percent"), "Der Abstand"), orders);
        }
    }
}
