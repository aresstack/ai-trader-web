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
import java.util.stream.Collectors;

/** An order of the user is executed: on the alarm's security, or any at all. */
public record OrderCondition() implements AlertCondition {
    public static final String KIND = "order_done";
    /** So many of several are named. */
    private static final int NAMED = 4;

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
        int count = orders.found().size();
        String newest = orders.newest().title();
        boolean any = now.alert().instrument() == null;
        String headline = count == 1 ? "Order ausgeführt" : count + " Orders ausgeführt";
        String sentence = count == 1 ? (any ? "Deine Order ist ausgeführt: " : ": Deine Order ist ausgeführt, ") + newest
                : (any ? "" : ": ") + count + " deiner Orders sind ausgeführt, zuletzt " + newest;
        return Finding.hit(new Finding.Hit(null, headline, sentence, lines(orders.found().reversed()), orders.time()), orders.memory());
    }

    /** One line per order; several come together when they were executed while nobody watched. */
    private static String lines(List<Happening> orders) {
        String named = orders.stream().limit(NAMED).map(Happening::title).collect(Collectors.joining("\n"));
        return orders.size() > NAMED ? named + "\nund " + (orders.size() - NAMED) + " weitere" : named;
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

        /** It is about the orders there are, whatever their securities. */
        @Override public boolean takesList() {
            return false;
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
