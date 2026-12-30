package com.aresstack.aitrader.application.journal;

import java.util.Objects;

/**
 * One account in the journal.
 *
 * @param id       names the account; its trades carry it
 * @param name     as the user reads it
 * @param practice play money; never added to a real account
 * @param past     the account is closed or was started over, its trades are only looked back at
 */
public record JournalBook(String id, String name, boolean practice, boolean past) {
    public JournalBook {
        Objects.requireNonNull(id, "id");
        name = name == null || name.isBlank() ? (practice ? "Übungskonto" : "Depot") : name.strip();
    }

    JournalBook asPast() {
        return new JournalBook(id, name, practice, true);
    }
}
