package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventKind;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calendar is read without anybody looking at it, what a window waits for comes first, and never two at a time. */
class CalendarUpkeepTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 18);
    private static final EventQuery NEAR = EventQuery.between(TODAY.minusDays(4), TODAY.plusDays(9));
    private Instant now = Instant.parse("2027-01-18T11:00:00Z");
    private final EventCalendar calendar = new EventCalendar(new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    });
    private final List<EventQuery> asked = new ArrayList<>();
    private final List<Duration> delays = new ArrayList<>();
    private final List<Runnable> later = new ArrayList<>();
    private boolean more;

    private CalendarUpkeep upkeep(Executor worker) {
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() { return "Test"; }
            @Override public EventFeed load(EventQuery query) {
                asked.add(query);
                return new EventFeed(List.of(), List.of(), List.of(), true, more);
            }
        });
        return new CalendarUpkeep(calendar, worker, (delay, task) -> {
            delays.add(delay);
            later.add(task);
        });
    }

    @Test void theNearDaysAreReadAgainAndAgainAndTheWeeksAfterThemOnceADay() {
        CalendarUpkeep upkeep = upkeep(Runnable::run);
        upkeep.start(Duration.ZERO);
        assertTrue(asked.contains(NEAR));
        assertTrue(asked.stream().anyMatch(query -> query.kinds().equals(Set.of(EventKind.ECONOMIC_RELEASE)) && query.to().isBefore(TODAY)),
                "the last release of a monthly figure is known as well");
        for (int days = 0; days <= 35; days++) {
            LocalDate day = TODAY.plusDays(days);
            assertTrue(asked.stream().anyMatch(query -> query.kinds().contains(EventKind.EARNINGS_RELEASE) && !day.isBefore(query.from()) && !day.isAfter(query.to())), day.toString());
        }
        assertTrue(asked.stream().filter(query -> query.to().isAfter(NEAR.to())).noneMatch(query -> query.kinds().contains(EventKind.EX_DIVIDEND)),
                "hundreds of funds pay out every month; nobody waits for them weeks ahead");
        assertEquals(List.of(CalendarUpkeep.LOOK_AGAIN), delays);

        asked.clear();
        now = now.plus(CalendarUpkeep.LOOK_AGAIN);
        later.get(0).run();
        assertEquals(List.of(NEAR), asked);
        now = now.plus(CalendarUpkeep.FAR_AGAIN);
        later.get(1).run();
        assertTrue(asked.size() > 2, "the next day all weeks are looked at again");
        assertFalse(upkeep.busy());
    }

    @Test void aSourceWithMoreToReadGoesOnSoon() {
        more = true;
        CalendarUpkeep upkeep = upkeep(Runnable::run);
        upkeep.start(Duration.ZERO);
        assertEquals(List.of(CalendarUpkeep.CONTINUE), delays);
        int first = asked.size();
        more = false;
        later.get(0).run();
        assertEquals(2 * first, asked.size(), "the weeks further on are not through before the source says so");
        assertEquals(CalendarUpkeep.LOOK_AGAIN, delays.get(1));
    }

    @Test void whatAWindowShowsComesFirstAndNothingRunsTwice() {
        List<Runnable> queue = new ArrayList<>();
        CalendarUpkeep upkeep = upkeep(queue::add);
        List<Boolean> states = new ArrayList<>();
        upkeep.onChange(() -> states.add(upkeep.busy()));
        upkeep.start(Duration.ZERO);
        EventQuery march = EventQuery.between(LocalDate.of(2027, 3, 1), LocalDate.of(2027, 3, 7));
        EventQuery april = EventQuery.between(LocalDate.of(2027, 4, 5), LocalDate.of(2027, 4, 11));
        upkeep.read(march);
        upkeep.read(april);
        upkeep.read(april);
        assertEquals(1, queue.size(), "one worker, however many windows ask");
        assertTrue(upkeep.busy());

        queue.get(0).run();
        assertEquals(List.of(april, march), asked.subList(0, 2), "the week looked at last comes first");
        assertTrue(asked.contains(NEAR));
        assertEquals(List.of(true, false), states);

        // An outdated plan does nothing: the request below has made a newer one.
        asked.clear();
        upkeep.read(march);
        queue.get(1).run();
        assertEquals(List.of(march), asked);
        later.get(0).run();
        assertEquals(2, queue.size());
        later.get(1).run();
        assertEquals(3, queue.size());
    }

    @Test void nothingIsReadAfterTheEnd() {
        CalendarUpkeep upkeep = upkeep(Runnable::run);
        upkeep.start(Duration.ofSeconds(10));
        assertEquals(List.of(), asked);
        upkeep.close();
        later.get(0).run();
        upkeep.read(NEAR);
        assertEquals(List.of(), asked);
    }
}
