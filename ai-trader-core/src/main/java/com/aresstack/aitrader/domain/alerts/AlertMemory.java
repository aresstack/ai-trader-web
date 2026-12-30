package com.aresstack.aitrader.domain.alerts;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.CRC32;

/**
 * What an alarm has to remember from one look to the next, also across a restart of the program. Immutable;
 * every condition uses names of its own.
 */
public record AlertMemory(Map<String, String> values) {
    public static final AlertMemory EMPTY = new AlertMemory(Map.of());
    /** So many handled happenings are remembered; older ones are never reported again by their sources. */
    private static final int REMEMBERED = 160;

    public AlertMemory {
        values = values == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    public Optional<String> get(String name) {
        return Optional.ofNullable(values.get(name));
    }

    public Optional<BigDecimal> number(String name) {
        try {
            return get(name).map(BigDecimal::new);
        } catch (NumberFormatException unreadable) {
            return Optional.empty();
        }
    }

    /** The same memory with one value changed; null forgets it. */
    public AlertMemory with(String name, String value) {
        if (value == null ? !values.containsKey(name) : value.equals(values.get(name))) return this;
        Map<String, String> changed = new LinkedHashMap<>(values);
        if (value == null) changed.remove(name);
        else changed.put(name, value);
        return new AlertMemory(changed);
    }

    /** Whether this happening was handled before. */
    public boolean handled(String id) {
        return handledIds().contains(short32(id));
    }

    /** Remembers happenings as handled, so none of them is reported twice. */
    public AlertMemory handledNow(List<String> ids) {
        if (ids.isEmpty()) return this;
        LinkedHashSet<String> all = new LinkedHashSet<>(handledIds());
        for (String id : ids) all.add(short32(id));
        List<String> kept = new ArrayList<>(all);
        if (kept.size() > REMEMBERED) kept = kept.subList(kept.size() - REMEMBERED, kept.size());
        return with(HANDLED, String.join(" ", kept));
    }

    private static final String HANDLED = "handled";

    private List<String> handledIds() {
        String stored = values.getOrDefault(HANDLED, "");
        return stored.isEmpty() ? List.of() : List.of(stored.split(" "));
    }

    /** Ids of news are whole addresses; their check value is enough to know them again. */
    private static String short32(String id) {
        CRC32 check = new CRC32();
        check.update(id.getBytes(StandardCharsets.UTF_8));
        return Long.toString(check.getValue(), 36) + Integer.toString(id.length(), 36);
    }
}
