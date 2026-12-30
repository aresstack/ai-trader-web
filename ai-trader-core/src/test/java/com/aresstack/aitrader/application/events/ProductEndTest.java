package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventKind;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The day a warrant of the user ends, among the other dates of the calendar. An invented warrant. */
class ProductEndTest {
    private static final Instant READ = Instant.parse("2027-01-14T10:00:00Z");
    private static final LocalDate TODAY = LocalDate.of(2027, 1, 14), LAST = LocalDate.of(2027, 1, 20);
    private static final Instrument WARRANT = new Instrument("DEMO01", "Call Nordlicht 100", "STU", "EUR", "", "DEMO01", null, List.of(), "", "Optionsschein");
    private static final OwnValue OWN = new OwnValue(WARRANT.name(), Set.of("DEMO01"), OwnValue.Relation.HELD, "", WARRANT);

    private static CalendarItem end() {
        return ProductEnd.of(WARRANT.name(), WARRANT.id(), LAST, OWN, READ);
    }

    @Test void itIsAnOwnDateThatBelongsToTheExpiriesAndToNoOtherChoice() {
        CalendarItem end = end();
        assertEquals(EventKind.EXPIRY, end.entry().kind());
        assertEquals(LAST, end.day());
        assertTrue(end.mine());
        assertEquals(List.of(CalendarSelection.MINE, CalendarSelection.IMPORTANT, CalendarSelection.EXPIRY, CalendarSelection.ALL),
                Arrays.stream(CalendarSelection.values()).filter(choice -> choice.shows(end)).toList());
        assertFalse(end.group().company(), "a warrant has neither reports nor a portrait");
        assertTrue(end.group().security());
    }

    @Test void itIsNamedWithTheWarrantInEveryText() {
        CalendarItem end = end();
        assertEquals("Letzter Tag", CalendarText.note(end));
        assertEquals("Mittwoch, 20. Januar: Letzter Tag von Call Nordlicht 100 (im Depot)", CalendarText.line(end, TODAY));
        assertEquals("Bedingungen des Scheins", CalendarText.sources(end));
        assertEquals("Call Nordlicht 100: Letzter Tag morgen", ReminderTime.LAST_SESSION.title(end));
        String file = CalendarFile.of(List.of(end), READ, null).replace("\r\n ", "");
        assertTrue(file.contains("SUMMARY:Call Nordlicht 100: Letzter Tag\r\n") && file.contains("DTSTART;VALUE=DATE:20270120"), file);
    }

    @Test void twoReadingsOfTheSameTermsAreTheSameDate() {
        assertEquals(end(), end(), "otherwise every look at the depot would redraw the calendar");
        CalendarItem other = ProductEnd.of("Put Nordlicht 80", "DEMO02", LAST, OWN, READ);
        assertFalse(end().key().equals(other.key()));
        assertFalse(end().id().equals(other.id()));
    }
}
