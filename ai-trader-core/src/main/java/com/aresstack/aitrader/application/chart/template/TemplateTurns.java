package com.aresstack.aitrader.application.chart.template;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.PanelSettings.ChartSettings;

import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

/**
 * What one open chart window looks like when it turns to another kind of security, e.g. from a share to an index.
 *
 * <p>As long as the user has chosen a template for neither kind, the chart stays as it is. Otherwise it takes the template
 * of the new kind, and what the user has changed for the former one is there again when the window comes back to it.
 */
public final class TemplateTurns implements AutoCloseable {
    private final ChartTemplates templates;
    private final Map<ChartedKind, ChartSettings> before = new EnumMap<>(ChartedKind.class);
    private final Subscription changes;
    private Map<ChartedKind, String> defaults;
    private ChartedKind kind;

    public TemplateTurns(ChartTemplates templates) {
        this.templates = Objects.requireNonNull(templates, "templates");
        defaults = chosen(templates);
        changes = templates.observe(this::changed);
    }

    /** Templates that cannot be read never keep a chart from showing something else. */
    private static Map<ChartedKind, String> chosen(ChartTemplates templates) {
        try {
            return templates.snapshot().defaults();
        } catch (RuntimeException unreadable) {
            return Map.of();
        }
    }

    /**
     * @param next what the window shows from now on
     * @param now  what the chart looks like
     * @return what it is to look like
     */
    public synchronized ChartSettings turn(ChartedKind next, ChartSettings now) {
        ChartedKind last = kind;
        kind = next;
        if (last == null || last == next || next == null) return now;
        before.put(last, now);
        if (!defaults.containsKey(last) && !defaults.containsKey(next)) return now;
        ChartSettings known = before.get(next);
        return known != null ? known : templates.startOf(next).applyTo(now);
    }

    /** Another template for a kind counts more than what the window looked like before. */
    private synchronized void changed(ChartTemplateSet set) {
        if (set.defaults().equals(defaults)) return;
        for (ChartedKind one : ChartedKind.values()) {
            if (!Objects.equals(defaults.get(one), set.defaults().get(one))) before.remove(one);
        }
        defaults = set.defaults();
    }

    @Override public void close() {
        changes.close();
    }
}
