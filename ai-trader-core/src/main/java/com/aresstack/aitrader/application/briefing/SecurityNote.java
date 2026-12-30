package com.aresstack.aitrader.application.briefing;

import java.time.Instant;
import java.util.Objects;

/**
 * A note about one security, written by the user or by one of his advisors.
 *
 * @param key    the security, see {@link Subject#key()}
 * @param name   its name when the note was written, for lists over many securities
 * @param author "Ich" for the user, else the advisor's name
 */
public record SecurityNote(String id, String key, String name, String author, String text, Instant written, Instant changed) {
    public static final String USER = "Ich";

    public SecurityNote {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(written, "written");
        name = name == null ? "" : name;
        author = author == null || author.isBlank() ? USER : author.strip();
        text = text == null ? "" : text.strip();
        changed = changed == null ? written : changed;
    }

    public boolean own() {
        return author.equals(USER);
    }
}
