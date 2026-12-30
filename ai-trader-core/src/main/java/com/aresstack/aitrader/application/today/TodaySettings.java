package com.aresstack.aitrader.application.today;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

/**
 * What the user arranged on the page "Heute".
 *
 * @param order   the cards in the user's own order; empty while the time of day decides
 * @param hidden  the cards that do not appear
 * @param chosen  what single cards show, e.g. the markets, by the key of the card; a card without an entry shows its own choice
 * @param welcome whether the invitations of the very first start have been shown
 */
public record TodaySettings(List<String> order, List<String> hidden, Map<String, List<String>> chosen, boolean welcome) {
    public static final TodaySettings NONE = new TodaySettings(List.of(), List.of(), Map.of(), false);

    public TodaySettings {
        order = order == null ? List.of() : List.copyOf(new LinkedHashSet<>(order));
        hidden = hidden == null ? List.of() : List.copyOf(new LinkedHashSet<>(hidden));
        Map<String, List<String>> copy = new LinkedHashMap<>();
        if (chosen != null) chosen.forEach((key, values) -> copy.put(key, List.copyOf(values)));
        chosen = java.util.Collections.unmodifiableMap(copy);
    }

    public TodaySettings ordered(List<String> keys) {
        return new TodaySettings(keys, hidden, chosen, welcome);
    }

    public TodaySettings hide(String key, boolean away) {
        List<String> keys = new ArrayList<>(hidden);
        keys.remove(key);
        if (away) keys.add(key);
        return new TodaySettings(order, keys, chosen, welcome);
    }

    public TodaySettings choose(String card, List<String> keys) {
        Map<String, List<String>> next = new LinkedHashMap<>(chosen);
        if (keys == null || keys.isEmpty()) next.remove(card);
        else next.put(card, keys);
        return new TodaySettings(order, hidden, next, welcome);
    }

    public TodaySettings welcomed() {
        return new TodaySettings(order, hidden, chosen, true);
    }
}
