package com.aresstack.aitrader.application.shortcut;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * A key combination independent of any UI toolkit: modifiers plus one key name. Key names follow
 * the usual desktop names ({@code "K"}, {@code "1"}, {@code "Tab"}, {@code "F11"}, {@code "Comma"}),
 * compared case-insensitively. {@link #text()} is the stored form, e.g. {@code "Ctrl+Shift+K"};
 * {@link #display()} the German label, e.g. {@code "Strg+Umschalt+K"}.
 */
public record KeyChord(boolean ctrl, boolean alt, boolean shift, boolean meta, String key) {
    /** Not Ctrl+Z: a focused field takes it first, everywhere else it means taking back the last closing or deleting. */
    private static final Set<String> EDITING_KEYS = Set.of("A", "C", "V", "X", "Y");
    private static final Map<String, String> DISPLAY_KEYS = Map.of("Comma", ",", "Period", ".", "Plus", "+",
            "Minus", "-", "Escape", "Esc", "Delete", "Entf", "Insert", "Einfg", "Space", "Leertaste",
            "Page Up", "Bild auf", "Page Down", "Bild ab");

    public KeyChord {
        key = normalize(Objects.requireNonNull(key, "key"));
        if (key.isEmpty()) throw new IllegalArgumentException("Taste fehlt.");
    }

    public static KeyChord ctrl(String key) {
        return new KeyChord(true, false, false, false, key);
    }

    public static KeyChord ctrlShift(String key) {
        return new KeyChord(true, false, true, false, key);
    }

    public static KeyChord plain(String key) {
        return new KeyChord(false, false, false, false, key);
    }

    /** Parse the stored form; German modifier names are accepted as well. */
    public static KeyChord parse(String text) {
        if (text == null || text.isBlank()) throw new IllegalArgumentException("Leere Tastenkombination.");
        // "Ctrl+" or "++" name no key; split() would silently drop the empty trailing part.
        if (text.strip().endsWith("+")) throw new IllegalArgumentException("Taste fehlt: " + text);
        String[] parts = text.strip().split("\\s*\\+\\s*");
        if (parts.length == 0 || parts[parts.length - 1].isBlank()) throw new IllegalArgumentException("Taste fehlt: " + text);
        if (parts.length == 0 || parts[parts.length - 1].isBlank()) {
            throw new IllegalArgumentException("Taste fehlt: " + text);
        }
        boolean ctrl = false, alt = false, shift = false, meta = false;
        for (int i = 0; i < parts.length - 1; i++) {
            switch (parts[i].toLowerCase(Locale.ROOT)) {
                case "ctrl", "control", "strg" -> ctrl = true;
                case "alt" -> alt = true;
                case "shift", "umschalt" -> shift = true;
                case "meta", "cmd", "win" -> meta = true;
                default -> throw new IllegalArgumentException("Unbekannte Zusatztaste: " + parts[i]);
            }
        }
        return new KeyChord(ctrl, alt, shift, meta, parts[parts.length - 1]);
    }

    public static Optional<KeyChord> tryParse(String text) {
        try {
            return Optional.of(parse(text));
        } catch (IllegalArgumentException invalid) {
            return Optional.empty();
        }
    }

    public String text() {
        return join("Ctrl", "Alt", "Shift", "Meta", key);
    }

    public String display() {
        return join("Strg", "Alt", "Umschalt", "Meta", DISPLAY_KEYS.getOrDefault(key, key));
    }

    /** F1 to F24 may be used without a modifier because they never type text. */
    public boolean functionKey() {
        return key.matches("F([1-9]|1[0-9]|2[0-4])");
    }

    /**
     * Why this combination must not be a global shortcut, if at all: plain keys would fire while
     * typing in text fields, and the editing combinations belong to the focused input.
     */
    public Optional<String> problem() {
        if (!ctrl && !alt && !meta && !functionKey()) {
            return Optional.of("braucht Strg, Alt oder eine Funktionstaste, sonst löst Tippen in Eingabefeldern sie aus");
        }
        if (ctrl && !alt && !meta && !shift && EDITING_KEYS.contains(key)) {
            return Optional.of("ist für Kopieren, Einfügen, Ausschneiden, Alles markieren und Wiederholen reserviert");
        }
        if (alt && !ctrl && !meta && "F4".equals(key)) {
            return Optional.of("schließt unter Windows das Fenster");
        }
        return Optional.empty();
    }

    @Override public String toString() {
        return text();
    }

    private String join(String ctrlName, String altName, String shiftName, String metaName, String keyName) {
        List<String> parts = new ArrayList<>();
        if (ctrl) parts.add(ctrlName);
        if (alt) parts.add(altName);
        if (shift) parts.add(shiftName);
        if (meta) parts.add(metaName);
        parts.add(keyName);
        return String.join("+", parts);
    }

    /** Capitalise each word: "page up" and "PAGE UP" both become "Page Up", "f11" becomes "F11". */
    private static String normalize(String raw) {
        String[] words = raw.strip().split("\\s+");
        StringBuilder result = new StringBuilder();
        for (String word : words) {
            if (word.isEmpty()) continue;
            if (!result.isEmpty()) result.append(' ');
            result.append(word.substring(0, 1).toUpperCase(Locale.ROOT)).append(word.substring(1).toLowerCase(Locale.ROOT));
        }
        return result.toString();
    }
}
