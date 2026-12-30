package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** An order of the user is executed: on the alarm's security, or any at all. */
public record OrderCondition() implements AlertCondition {
    public static final String KIND = "order_done";

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        return Map.of();
    }

    @Override public String text(Alert alert) {
        return alert.instrument() == null ? "eine Order wird ausgeführt" : "deine Order wird ausgeführt";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.happenings(Happening.ORDERS));
    }

    @Override public Finding check(Situation now) {
        NewOnes orders = NewOnes.of(now, order -> order.source().equals(Happening.ORDERS)
                && (now.alert().instrument() == null || order.about(now.alert().instrument())));
        if (orders.none()) return Finding.nothing(orders.memory());
        return Finding.hit(new Finding.Hit(null, "Order ausgeführt", now.alert().instrument() == null
                ? "Deine Order ist ausgeführt: " + orders.newest().title() : ": Deine Order ist ausgeführt, " + orders.newest().title(),
                orders.newest().title() + orders.more(), orders.newest().time()), orders.memory());
    }

    /** "Order ausgeführt" in the list of kinds. */
    public static final class Kind implements AlertKind {
        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Order ausgeführt";
        }

        @Override public String group() {
            return ORDERS;
        }

        @Override public List<AlertField> fields() {
            return List.of();
        }

        @Override public boolean needsInstrument() {
            return false;
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new OrderCondition();
        }
    }
}
