package demo.ui.fx.notify;

import com.aresstack.aitrader.application.notify.Notice;
import com.aresstack.aitrader.domain.Instrument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What needs no window: the quiet hours, ringing again, the history and the way a time is said. */
class NoticeRulesTest {
    private static final Instant NOW = Instant.parse("2026-03-02T11:30:00Z");
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final Instrument DEMO = new Instrument("DEMO-A", "Demo Industrie AG", "Xetra", "EUR");

    @TempDir Path folder;

    private static Notice notice(String id, Instant time) {
        return new Notice(id, Notice.Kind.ALARM, "Demo Industrie AG unter 98,50 €", "98,42 €", DEMO, time, null);
    }

    @Test void theQuietHoursGoOverMidnight() {
        NoticeSettings.Choice night = NoticeSettings.Choice.STANDARD.withQuiet(true, LocalTime.of(23, 0), LocalTime.of(7, 0));
        assertTrue(night.silentAt(LocalTime.of(23, 0)));
        assertTrue(night.silentAt(LocalTime.of(3, 0)));
        assertFalse(night.silentAt(LocalTime.of(7, 0)));
        assertFalse(night.silentAt(LocalTime.of(22, 59)));
        NoticeSettings.Choice noon = night.withQuiet(true, LocalTime.of(12, 0), LocalTime.of(13, 0));
        assertTrue(noon.silentAt(LocalTime.of(12, 30)));
        assertFalse(noon.silentAt(LocalTime.of(13, 0)));
        assertFalse(night.withQuiet(false, night.from(), night.until()).silentAt(LocalTime.of(3, 0)));
    }

    @Test void theChoiceIsKeptAndAMissingOrDamagedValueFallsBackAlone() throws Exception {
        Path file = folder.resolve("settings.json");
        NoticeSettings settings = new NoticeSettings();
        settings.install(file);
        List<String> told = new ArrayList<>();
        settings.onChange(() -> told.add("changed"));
        settings.change(choice -> choice.withSound("harfe").withSpeak(false).withQuiet(true, LocalTime.of(21, 30), LocalTime.of(8, 0)));
        settings.change(choice -> choice);
        assertEquals(List.of("changed"), told, "nothing changed the second time");
        NoticeSettings again = new NoticeSettings();
        again.install(file);
        assertEquals(settings.current(), again.current());
        java.nio.file.Files.writeString(file, "{\"schema\":1,\"data\":{\"sound\":\"harfe\",\"quietFrom\":\"abends\"}}");
        again.install(file);
        assertEquals(NoticeSettings.Choice.STANDARD.withSound("harfe"), again.current());
    }

    @Test void anUnconfirmedAlarmRingsAgainInGrowingDistance() {
        Repeats repeats = new Repeats();
        repeats.add("a", NOW);
        assertEquals(List.of(), repeats.due(NOW.plusSeconds(59)));
        assertEquals(List.of("a"), repeats.due(NOW.plusSeconds(60)));
        assertEquals(List.of(), repeats.due(NOW.plusSeconds(61)));
        assertEquals(List.of("a"), repeats.due(NOW.plus(Duration.ofMinutes(3))));
        assertEquals(List.of(), repeats.due(NOW.plus(Duration.ofMinutes(7))));
        assertEquals(List.of("a"), repeats.due(NOW.plus(Duration.ofMinutes(8))));
        repeats.drop("a");
        assertFalse(repeats.any());
        assertEquals(List.of(), repeats.due(NOW.plus(Duration.ofDays(1))));
    }

    @Test void theHistoryComesBackAfterARestartWithWhatWasRead() {
        Path file = folder.resolve("history.json");
        NoticeHistory history = new NoticeHistory(file, Runnable::run);
        history.add(notice("a", NOW), false);
        history.add(notice("b", NOW.plusSeconds(60)), false);
        history.add(notice("late", NOW.minusSeconds(3600)), false);
        assertEquals(List.of("b", "a", "late"), ids(history), "what happened earlier stands further down, whenever it was found out");
        history.read("a");
        assertEquals(2, history.unread());

        NoticeHistory again = new NoticeHistory(file, Runnable::run);
        assertEquals(List.of("b", "a", "late"), ids(again));
        assertEquals(2, again.unread());
        Notice old = again.entries().getFirst().notice();
        assertEquals("Demo Industrie AG unter 98,50 €", old.title());
        assertEquals(DEMO, old.instrument());
        assertNull(again.open(old));
        Runnable chart = () -> { };
        again.openWith(notice -> notice.instrument() == null ? null : chart);
        assertSame(chart, again.open(old));
        again.readAll();
        assertEquals(0, new NoticeHistory(file, Runnable::run).unread());
        again.clear();
        assertEquals(List.of(), ids(new NoticeHistory(file, Runnable::run)));
    }

    @Test void whatIsToldWhileTheFileIsReadStaysOnTop() {
        Path file = folder.resolve("history.json");
        new NoticeHistory(file, Runnable::run).add(notice("old", NOW), true);
        List<Runnable> later = new ArrayList<>();
        NoticeHistory history = new NoticeHistory(file, later::add);
        history.add(notice("new", NOW.plusSeconds(60)), false);
        while (!later.isEmpty()) later.removeFirst().run();
        assertEquals(List.of("new", "old"), ids(history));
        assertEquals(List.of("new", "old"), ids(new NoticeHistory(file, Runnable::run)));
    }

    @Test void whatIsConfirmedBeforeTheFileIsReadCountsAsRead() {
        Path file = folder.resolve("history.json");
        NoticeHistory earlier = new NoticeHistory(file, Runnable::run);
        earlier.add(notice("a", NOW), false);
        earlier.add(notice("b", NOW.plusSeconds(60)), false);
        List<Runnable> later = new ArrayList<>();
        NoticeHistory history = new NoticeHistory(file, later::add);
        history.read("a");
        while (!later.isEmpty()) later.removeFirst().run();
        assertEquals(List.of("b", "a"), ids(history));
        assertEquals(1, history.unread());
        assertEquals(1, new NoticeHistory(file, Runnable::run).unread(), "it is written down");
    }

    @Test void anAlarmThatGoesOffAgainLeavesTheEarlierTimeInTheHistory() {
        Path file = folder.resolve("history.json");
        NoticeHistory history = new NoticeHistory(file, Runnable::run);
        history.add(notice("a", NOW), false);
        history.add(notice("a", NOW.plusSeconds(60)), false);
        assertEquals(1, history.entries().size(), "nobody has seen the first one: the newest word on it is enough");
        history.read("a");
        history.add(notice("a", NOW.plusSeconds(3600)), false);
        assertEquals(List.of(NOW.plusSeconds(3600), NOW.plusSeconds(60)), history.entries().stream().map(entry -> entry.notice().time()).toList());
        assertEquals(1, history.unread());
        history.amend(notice("a", NOW.plusSeconds(3600)).reading("Mehr dazu"));
        assertEquals(List.of("Mehr dazu", "98,42 €"), history.entries().stream().map(entry -> entry.notice().text()).toList(), "what is found out belongs to the newest");
        assertEquals(2, new NoticeHistory(file, Runnable::run).entries().size());

        history.add(new Notice("problem", Notice.Kind.PROBLEM, "Quelle antwortet nicht", "", NOW), true);
        history.add(new Notice("problem", Notice.Kind.PROBLEM, "Quelle antwortet nicht", "", NOW.plusSeconds(7200)), true);
        assertEquals(1, history.entries().stream().filter(entry -> entry.notice().id().equals("problem")).count(), "the same problem is told once");
    }

    @Test void aTimeIsSaidAsOneSaysIt() {
        assertEquals("12:30", NoticeTimes.moment(NOW, NOW.plusSeconds(60), BERLIN));
        assertEquals("gestern 12:30", NoticeTimes.moment(NOW, NOW.plus(Duration.ofDays(1)), BERLIN));
        assertEquals("Montag 12:30", NoticeTimes.moment(NOW, NOW.plus(Duration.ofDays(3)), BERLIN));
        assertEquals("02.03. 12:30", NoticeTimes.moment(NOW, NOW.plus(Duration.ofDays(9)), BERLIN));
    }

    @Test void aDayOfWhichNoTimeIsKnownIsSaidWithoutOne() {
        Instant day = NOW.atZone(BERLIN).toLocalDate().atStartOfDay(BERLIN).toInstant();
        assertEquals("gestern", NoticeTimes.moment(day, NOW.plus(Duration.ofDays(1)), BERLIN));
        assertEquals("Montag", NoticeTimes.moment(day, NOW.plus(Duration.ofDays(3)), BERLIN));
        assertEquals("02.03.", NoticeTimes.moment(day, NOW.plus(Duration.ofDays(9)), BERLIN));
        assertEquals("00:00", NoticeTimes.moment(day, NOW, BERLIN), "today it is a time like any other");
        assertEquals("", NoticeTimes.clock(day, BERLIN));
        assertEquals("12:30", NoticeTimes.clock(NOW, BERLIN));
    }

    private static List<String> ids(NoticeHistory history) {
        return history.entries().stream().map(entry -> entry.notice().id()).toList();
    }
}
