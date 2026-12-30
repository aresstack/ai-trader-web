package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.port.Subscription;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Notes about a security: kept for good, the newest first, from the user and from his advisors. */
class SecurityNotesTest {
    private Instant now = Instant.parse("2026-03-04T18:00:00Z");
    private final Clock clock = new Clock() {
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<SecurityNote> saved = new ArrayList<>();
    private final SecurityNotes.Store store = new SecurityNotes.Store() {
        @Override public List<SecurityNote> load() { return List.copyOf(saved); }
        @Override public void save(List<SecurityNote> notes) {
            saved.clear();
            saved.addAll(notes);
        }
    };

    @Test void notesAreKeptPerSecurityTheNewestFirst() {
        SecurityNotes notes = new SecurityNotes(store, clock);
        SecurityNote first = notes.add("us0000000010", "Demo Chip Corp", "", "  Warten auf 90  ").orElseThrow();
        SecurityNote sameMoment = notes.add("US0000000010", "Demo Chip Corp", "Nora", "Zahlen am 12.").orElseThrow();
        assertFalse(first.id().equals(sameMoment.id()));
        now = now.plusSeconds(60);
        notes.add("DE0000000077", "Demo Halbleiter AG", null, "Anderer Wert");
        assertTrue(notes.add("US0000000010", "Demo Chip Corp", "", "   ").isEmpty());
        assertTrue(first.own());
        assertEquals("Warten auf 90", first.text());
        SecurityNotes nextStart = new SecurityNotes(store, clock);
        assertEquals(2, nextStart.of("US0000000010").size());
        assertEquals("Anderer Wert", nextStart.all().getFirst().text());
        assertEquals("Nora", nextStart.of(" US0000000010 ").stream().filter(note -> !note.own()).findFirst().orElseThrow().author());
    }

    @Test void aNoteCanBeChangedDeletedAndPutBack() {
        SecurityNotes notes = new SecurityNotes(store, clock);
        List<String> told = new ArrayList<>();
        Subscription listening = notes.onChange(told::add);
        SecurityNote note = notes.add("X1", "Demo", "", "Eins").orElseThrow();
        now = now.plusSeconds(60);
        notes.change(note.id(), "Zwei");
        assertEquals("Zwei", notes.of("X1").getFirst().text());
        assertEquals(note.written(), notes.of("X1").getFirst().written());
        assertEquals(now, notes.of("X1").getFirst().changed());
        notes.change(note.id(), "Zwei");
        assertEquals(2, told.size(), "der gleiche Text ist keine Änderung");
        notes.change(note.id(), " ");
        assertTrue(notes.of("X1").isEmpty());
        assertTrue(saved.isEmpty());
        notes.restore(note);
        notes.restore(note);
        assertEquals(1, notes.of("X1").size());
        listening.close();
        notes.delete(note.id());
        notes.delete("gibt es nicht");
        assertEquals(List.of("X1", "X1", "X1", "X1"), told);
    }
}
