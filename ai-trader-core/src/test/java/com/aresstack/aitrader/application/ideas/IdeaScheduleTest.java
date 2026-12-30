package com.aresstack.aitrader.application.ideas;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IdeaScheduleTest {
    @Test void theIdeasAreReadyBeforeNewYorkOpens() {
        Instant morning = Instant.parse("2026-07-14T07:00:00Z");
        assertFalse(IdeaSchedule.due(morning, Instant.parse("2026-07-14T12:59:00Z")));
        assertTrue(IdeaSchedule.due(morning, Instant.parse("2026-07-14T13:00:00Z")), "15:00 in Berlin");
    }

    @Test void whoStartsInTheEveningCatchesUpAtOnce() {
        assertTrue(IdeaSchedule.due(null, Instant.parse("2026-07-14T17:00:00Z")));
        assertTrue(IdeaSchedule.due(Instant.parse("2026-07-13T20:50:00Z"), Instant.parse("2026-07-14T17:00:00Z")));
        assertFalse(IdeaSchedule.due(Instant.parse("2026-07-14T16:20:00Z"), Instant.parse("2026-07-14T17:00:00Z")));
    }

    @Test void nothingIsWorkedOutTwiceOverTheWeekend() {
        Instant friday = Instant.parse("2026-07-17T20:50:00Z");
        assertFalse(IdeaSchedule.due(friday, Instant.parse("2026-07-19T18:00:00Z")));
        assertTrue(IdeaSchedule.due(friday, Instant.parse("2026-07-20T06:31:00Z")), "Monday before Xetra opens");
        assertEquals(Instant.parse("2026-07-17T20:45:00Z"), IdeaSchedule.latest(Instant.parse("2026-07-19T18:00:00Z")));
    }
}
