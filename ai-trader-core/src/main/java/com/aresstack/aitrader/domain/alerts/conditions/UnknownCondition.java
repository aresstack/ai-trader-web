package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.util.Map;
import java.util.Set;

/**
 * Stands for a stored alarm whose kind this version does not know, or whose settings it cannot read. It never
 * goes off, but it is kept as it is, so nothing the user set is lost.
 */
public record UnknownCondition(String kind, Map<String, String> settings, String reason) implements AlertCondition {
    public UnknownCondition {
        settings = settings == null ? Map.of() : Map.copyOf(settings);
        reason = reason == null ? "" : reason;
    }

    @Override public String text(Alert alert) {
        return "Alarmart ist nicht verfügbar";
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of();
    }

    @Override public Finding check(Situation now) {
        return Finding.nothing(now.memory());
    }
}
