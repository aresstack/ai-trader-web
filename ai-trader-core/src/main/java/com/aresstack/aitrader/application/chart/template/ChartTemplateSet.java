package com.aresstack.aitrader.application.chart.template;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The user's templates in the order they are listed.
 *
 * @param defaults the template new charts of a kind start with; a kind without one starts with {@link ChartTemplate#STANDARD}
 */
public record ChartTemplateSet(List<ChartTemplate> templates, Map<ChartedKind, String> defaults) {
    public ChartTemplateSet {
        templates = templates == null ? List.of() : List.copyOf(templates);
        Map<ChartedKind, String> known = new EnumMap<>(ChartedKind.class);
        List<ChartTemplate> all = templates;
        if (defaults != null) defaults.forEach((kind, id) -> {
            if (all.stream().anyMatch(template -> template.id().equals(id))) known.put(kind, id);
        });
        defaults = Map.copyOf(known);
    }

    public static ChartTemplateSet empty() {
        return new ChartTemplateSet(List.of(), Map.of());
    }

    public Optional<ChartTemplate> find(String id) {
        return templates.stream().filter(template -> template.id().equals(id)).findFirst();
    }

    /** What the user has chosen for a kind; empty where charts start as they always do. */
    public Optional<ChartTemplate> chosen(ChartedKind kind) {
        return Optional.ofNullable(kind).map(defaults::get).flatMap(this::find);
    }
}
