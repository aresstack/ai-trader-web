package com.aresstack.aitrader.application.shortcut;

import java.util.Objects;

/**
 * A named command a key combination can trigger.
 *
 * @param id             stable identifier used in the stored file, e.g. {@code "search.global"}
 * @param label          German name shown in settings
 * @param category       group in settings, e.g. "Perspektiven"
 * @param defaultBinding factory binding, or {@code null} for none
 */
public record ShortcutAction(String id, String label, String category, KeyChord defaultBinding) {
    public ShortcutAction {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(category, "category");
    }
}
