package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;

/**
 * The same for every security of a list: "one of mine falls by 5 % today". It watches nothing by itself. Whoever keeps the
 * alarms sets an ordinary one for each security on the list and takes it away again when that one leaves.
 *
 * @param list what the list is found by
 * @param name what the user calls it; the list itself may be gone one day
 * @param each what is waited for with each of them
 */
public record ListCondition(String list, String name, AlertCondition each) implements AlertCondition {
    public static final String KIND = "list";
    private static final String NAME = "name", WHAT = "kind";
    /** In front of the names of the settings of {@link #each}. */
    private static final String EACH = "each.";

    public ListCondition {
        Objects.requireNonNull(each, "each");
        list = list == null ? "" : list.strip();
        name = name == null ? "" : name.strip();
        if (list.isEmpty()) throw new IllegalArgumentException("Für welche Liste der Alarm gilt, fehlt.");
        if (each instanceof ListCondition) throw new IllegalArgumentException("Ein Alarm gilt für eine Liste, nicht für eine Liste von Listen.");
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put(KIND, list);
        settings.put(NAME, name);
        settings.put(WHAT, each.kind());
        each.settings().forEach((setting, value) -> settings.put(EACH + setting, value));
        return settings;
    }

    /** @param conditions makes a condition from its kind and its settings */
    public static ListCondition read(Map<String, String> settings, BiFunction<String, Map<String, String>, AlertCondition> conditions) {
        Map<String, String> each = new HashMap<>();
        settings.forEach((setting, value) -> {
            if (setting.startsWith(EACH)) each.put(setting.substring(EACH.length()), value);
        });
        return new ListCondition(settings.get(KIND), settings.get(NAME), conditions.apply(settings.getOrDefault(WHAT, ""), each));
    }

    @Override public String about() {
        return about(name);
    }

    /** What stands for all the securities of a list where otherwise the name of one stands. */
    public static String about(String list) {
        return "Jeder in „" + list + "“";
    }

    @Override public String text(Alert alert) {
        return each.text(alert);
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of();
    }

    @Override public Finding check(Situation now) {
        return Finding.nothing(now.memory());
    }
}
