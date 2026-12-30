package com.aresstack.aitrader.application.notify;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class NotificationsTest {
    private static final Instant NOW = Instant.parse("2026-03-02T11:30:00Z");

    private static Notice notice(String id, String title) {
        return new Notice(id, Notice.Kind.ALARM, title, "", NOW);
    }

    @Test void theNewestComesFirstAndTheSameOccasionIsKeptOnce() {
        Notifications notifications = new Notifications();
        notifications.tell(notice("a", "Demo über 50"));
        notifications.tell(notice("b", "Demo unter 40"));
        notifications.tell(notice("a", "Demo über 51"));
        assertEquals(List.of("Demo über 51", "Demo unter 40"), notifications.recent().stream().map(Notice::title).toList());
    }

    @Test void keepsOnlySoManyNotices() {
        Notifications notifications = new Notifications();
        for (int at = 0; at < Notifications.KEPT + 5; at++) notifications.tell(notice("n" + at, "Meldung " + at));
        assertEquals(Notifications.KEPT, notifications.recent().size());
        assertEquals("n" + (Notifications.KEPT + 4), notifications.recent().getFirst().id());
    }

    @Test void aListenerThatFailsKeepsNothingFromTheOthers() {
        Notifications notifications = new Notifications();
        List<String> heard = new ArrayList<>();
        notifications.listen(notice -> { throw new IllegalStateException("kein Ton"); });
        var listening = notifications.listen(notice -> heard.add(notice.id()));
        notifications.tell(notice("a", "Demo über 50"));
        listening.close();
        notifications.tell(notice("b", "Demo unter 40"));
        assertEquals(List.of("a"), heard);
    }

    @Test void aNoticeNeedsATitle() {
        assertThrows(IllegalArgumentException.class, () -> notice("a", "  "));
    }
}
