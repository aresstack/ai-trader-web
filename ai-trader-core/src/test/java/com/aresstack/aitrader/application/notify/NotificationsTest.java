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

    @Test void moreIsKnownAboutWhatWasToldWithoutBeingNews() {
        Notifications notifications = new Notifications();
        List<String> told = new ArrayList<>(), amended = new ArrayList<>();
        notifications.listen(notice -> told.add(notice.id()));
        var listening = notifications.onAmended(notice -> amended.add(notice.text()));
        Notice first = notice("a", "Demo über 50");
        notifications.tell(first);
        notifications.tell(notice("b", "Demo unter 40"));
        notifications.amend(first.reading("50,10 €"));
        notifications.amend(notice("c", "Nie gemeldet").reading("nichts"));
        assertEquals(List.of("a", "b"), told);
        assertEquals(List.of("50,10 €"), amended);
        assertEquals(List.of("", "50,10 €"), notifications.recent().stream().map(Notice::text).toList(), "it stays in its place");
        listening.close();
        notifications.amend(first.reading("50,20 €"));
        assertEquals(1, amended.size());
    }

    @Test void whatWasDealtWithElsewhereIsSaidByItsId() {
        Notifications notifications = new Notifications();
        List<String> settled = new ArrayList<>();
        var listening = notifications.onSettled(settled::add);
        notifications.tell(notice("a", "Demo über 50"));
        notifications.settle("a");
        listening.close();
        notifications.settle("b");
        assertEquals(List.of("a"), settled);
        assertEquals(1, notifications.recent().size(), "it can still be looked up");
    }

    @Test void aNoticeCanCarryWordsToSayAndThingsToDo() {
        Notice plain = notice("a", "Demo über 50");
        assertEquals("", plain.spoken());
        assertEquals(List.of(), plain.actions());
        List<String> done = new ArrayList<>();
        Notice full = plain.saying(" Demo ist über 50 gestiegen. ").offering(Notice.Action.menu("Später",
                Notice.Action.of("In 15 Minuten", () -> done.add("15"))));
        assertEquals("Demo ist über 50 gestiegen.", full.spoken());
        full.actions().getFirst().choices().getFirst().run().run();
        assertEquals(List.of("15"), done);
        assertThrows(IllegalArgumentException.class, () -> new Notice.Action("Später", null, List.of()));
    }

    @Test void aNoticeNeedsATitle() {
        assertThrows(IllegalArgumentException.class, () -> notice("a", "  "));
    }
}
