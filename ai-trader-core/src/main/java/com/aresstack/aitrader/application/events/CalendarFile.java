package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventSubject;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.Locale;

/**
 * The calendar's items as a file that Outlook, Google and phones read (iCalendar, RFC 5545). A date without a
 * documented hour stands at the edge of its part of the day and says so in its title; one without any time
 * becomes an entry for the whole day. Reading a newer file moves entries instead of doubling them, because every
 * item keeps its identifier.
 */
public final class CalendarFile {
    private static final DateTimeFormatter UTC = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'").withZone(ZoneOffset.UTC);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final int LINE = 73;

    private CalendarFile() {
    }

    /** @param notes extra text for an item, e.g. the usual move after a report; may give an empty text */
    public static String of(Collection<CalendarItem> items, Instant now, java.util.function.Function<CalendarItem, String> notes) {
        StringBuilder text = new StringBuilder();
        line(text, "BEGIN:VCALENDAR");
        line(text, "VERSION:2.0");
        line(text, "PRODID:-//AiTrader//Ereigniskalender//DE");
        line(text, "CALSCALE:GREGORIAN");
        line(text, "METHOD:PUBLISH");
        for (CalendarItem item : items) event(text, item, now, notes == null ? "" : notes.apply(item));
        line(text, "END:VCALENDAR");
        return text.toString();
    }

    private static void event(StringBuilder text, CalendarItem item, Instant now, String extra) {
        GermanMoment moment = item.moment();
        line(text, "BEGIN:VEVENT");
        line(text, "UID:" + identifier(item) + "@aitrader");
        line(text, "DTSTAMP:" + UTC.format(now));
        line(text, "SEQUENCE:" + item.entry().revision());
        LocalTime from = moment.exact() ? moment.time() : moment.from() != null ? moment.from() : moment.until() != null ? moment.until().minusMinutes(30) : null;
        if (from == null) {
            line(text, "DTSTART;VALUE=DATE:" + DAY.format(moment.day()));
            line(text, "DTEND;VALUE=DATE:" + DAY.format(moment.day().plusDays(1)));
            line(text, "TRANSP:TRANSPARENT");
        } else {
            ZonedDateTime start = ZonedDateTime.of(moment.day(), from, GermanMoment.ZONE);
            line(text, "DTSTART:" + UTC.format(start.toInstant()));
            line(text, "DTEND:" + UTC.format(start.plusMinutes(30).toInstant()));
        }
        line(text, "SUMMARY:" + escaped(title(item)));
        String description = description(item, extra);
        if (!description.isEmpty()) line(text, "DESCRIPTION:" + escaped(description));
        line(text, "STATUS:" + (item.estimated() ? "TENTATIVE" : "CONFIRMED"));
        line(text, "END:VEVENT");
    }

    static String title(CalendarItem item) {
        String what = item.group().company() ? item.title() + ": " + item.group().label() : item.title();
        if (item.estimated()) return what + " (geschätzt)";
        GermanMoment moment = item.moment();
        return moment.exact() || moment.shortText().isEmpty() ? what : what + " (" + moment.shortText() + " Uhr)";
    }

    private static String description(CalendarItem item, String extra) {
        StringBuilder text = new StringBuilder();
        for (String part : new String[]{item.group() == CalendarItem.Group.REPORT ? EventPhrases.expectation(CalendarText.earnings(item)) : CalendarText.note(item),
                extra, item.topic() == null ? "" : item.topic().why(), CalendarText.certainty(item)}) {
            if (part == null || part.isBlank()) continue;
            if (!text.isEmpty()) text.append('\n');
            text.append(part.strip());
        }
        return text.toString();
    }

    /** The same date keeps its identifier in the next file, also after it moved. */
    private static String identifier(CalendarItem item) {
        CalendarEntry entry = item.entry();
        EventSubject subject = entry.subject();
        LocalDate first = entry.firstKnown().dated() ? entry.firstKnown().date() : item.day();
        String who = subject.company() ? subject.display() : item.country() + "-" + (item.topic() == null ? item.title() : item.topic().id());
        return (item.group().name() + "-" + who + "-" + first).toLowerCase(Locale.ROOT).replaceAll("[^\\p{Alnum}-]+", "-");
    }

    private static String escaped(String text) {
        return text.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace("\r", "").replace("\n", "\\n");
    }

    /** Lines are at most 75 bytes long; a longer one goes on after a break and a space, never inside a character. */
    private static void line(StringBuilder text, String content) {
        int bytes = 0;
        for (int index = 0; index < content.length(); ) {
            int point = content.codePointAt(index);
            String letter = new String(Character.toChars(point));
            int size = letter.getBytes(StandardCharsets.UTF_8).length;
            if (bytes + size > LINE) {
                text.append("\r\n ");
                bytes = 1;
            }
            text.append(letter);
            bytes += size;
            index += Character.charCount(point);
        }
        text.append("\r\n");
    }
}
