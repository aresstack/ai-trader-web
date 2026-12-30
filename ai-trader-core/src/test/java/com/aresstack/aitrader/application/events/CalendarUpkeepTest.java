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
import java.util.concurrent.Executor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The calendar is read without anybody looking at it, what a window waits for comes first, and never two at a time. */
class CalendarUpkeepTest {
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 18);
    private static final EventQuery USUAL = EventQuery.between(TODAY.minusDays(7), TODAY.plusDays(35));
    private final EventCalendar calendar = new EventCalendar(Clock.fixed(Instant.parse("2027-01-18T11:00:00Z"), ZoneId.of("Europe/Berlin")));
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

    @Test void theComingWeeksAreReadAgainAndAgain() {
        CalendarUpkeep upkeep = upkeep(Runnable::run);
        upkeep.start(Duration.ZERO);
        assertEquals(USUAL, asked.get(asked.size() - 1));
        assertTrue(asked.stream().anyMatch(query -> query.kinds().equals(java.util.Set.of(EventKind.ECONOMIC_RELEASE)) && query.to().isBefore(TODAY)),
                "the last release of a monthly figure is known as well");
        assertEquals(List.of(CalendarUpkeep.LOOK_AGAIN), delays);

        asked.clear();
        more = true;
        later.get(0).run();
        assertEquals(USUAL, asked.get(asked.size() - 1));
        assertEquals(CalendarUpkeep.CONTINUE, delays.get(1), "a source with more to read goes on soon");
        assertFalse(upkeep.busy());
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
        assertEquals(USUAL, asked.get(asked.size() - 1));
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
        upkeep.read(USUAL);
        assertEquals(List.of(), asked);
    }
}
