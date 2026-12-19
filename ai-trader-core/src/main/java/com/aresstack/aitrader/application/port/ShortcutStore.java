package com.aresstack.aitrader.application.port;

import java.util.Map;

/**
 * Persist the user's key bindings that differ from the defaults: action id to stored chord text,
 * an empty text meaning "deliberately unbound". Format is an adapter concern.
 */
public interface ShortcutStore {
    Map<String, String> load();

    void save(Map<String, String> overrides);
}
