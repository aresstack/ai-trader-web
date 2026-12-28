package com.aresstack.aitrader.adapter.feeds.events;

import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The entries are the markup of the release calendar as it stood on 2026-12-28. */
class DestatisCalendarTest {
    private Instant now = Instant.parse("2026-12-28T17:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneId.of("Europe/Berlin"); }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private static final EventQuery MONTH = EventQuery.between(LocalDate.of(2026, 12, 28), LocalDate.of(2027, 2, 28));
    private final List<String> asked = new ArrayList<>();
    @TempDir Path folder;

    private static String entry(String title, String note, String period, String release) {
        return "<div\n    class=\"c-result c-result--event-preview c-result--compact\">\n  <div class=\"row\">\n    <div class=\"column small-12\">\n"
                + "      <h3 class=\"c-result__heading\">" + title + "</h3>\n\n" + (note.isEmpty() ? "" : "      <p>" + note + "</p>\n")
                + "<ul class=\"c-result__meta c-result-meta c-result-meta--event\">\n\n        <li class=\"c-result-meta__item\">\n"
                + "            <strong>Berichtzeitraum</strong>: " + period + "</li>\n        <li class=\"c-result-meta__item\">\n"
                + "            <strong>Veröffentlichungstermin</strong>: " + release
                + "<a href=\"https://www.destatis.de/DE/Presse/Termine/2026/X.ics?view=renderICS#searchresults\" class=\"is-ics\">ICS/iCal</a>\n"
                + "          </li>\n        </ul>\n    </div>\n  </div>\n</div>\n";
    }

    private DestatisCalendar.Response answer(URI address) {
        String text = address.toString();
        asked.add(text.contains("?") ? text.substring(text.indexOf('?')) : "");
        if (text.endsWith("%253D2")) {
            return new DestatisCalendar.Response(200, entry("Verbraucherpreisindex", "", "Januar 2027", "17.02.2027"));
        }
        return new DestatisCalendar.Response(200, "<html><body>"
                + entry("Index der Außenhandelspreise", "", "November 2026", "30.12.2026 (Schlusstermin)")
                + entry("Verarbeitendes Gewerbe <sup>1</sup>\n          &mdash; Beschäftigte", "Schnellmeldung", "Jahr 2026", "04.01.2027")
                + entry("Verbraucherpreis&shy;index", "", "Dezember 2026", "06.01.2027") + "</body></html>");
    }

    private DestatisCalendar calendar() {
        return new DestatisCalendar(this::answer, clock, folder.resolve("destatis.properties"));
    }

    @Test
    void releaseDatesBecomeGermanEconomicEventsWithTitlePeriodAndDay() {
        EventFeed feed = calendar().load(MONTH);

        assertEquals(3, feed.events().size());
        MarketEvent prices = feed.events().get(0);
        assertEquals(EventKind.ECONOMIC_RELEASE, prices.kind());
        assertEquals("DE", prices.subject().country());
        assertEquals("Index der Außenhandelspreise", ((EventDetails.Economic) prices.details()).title());
        assertEquals("November 2026", prices.period());
        assertEquals(LocalDate.of(2026, 12, 30), prices.timing().date());
        // The latest possible day is not a confirmed day, and no time is invented.
        assertEquals(EventStatus.ESTIMATED, prices.status());
        assertEquals("Schlusstermin", prices.timing().rawText());
        assertEquals(null, prices.timing().exactTime());

        assertEquals("Verarbeitendes Gewerbe – Beschäftigte (Schnellmeldung)", ((EventDetails.Economic) feed.events().get(1).details()).title());
        assertEquals(EventStatus.CONFIRMED, feed.events().get(1).status());
        assertEquals("Verbraucherpreisindex", ((EventDetails.Economic) feed.events().get(2).details()).title());
    }

    @Test
    void onePagePerCallAndThirtySecondsBetweenTwoPages() {
        DestatisCalendar calendar = calendar();
        EventFeed first = calendar.load(MONTH);
        // The first page ends on 6 January, the period asked for reaches further.
        assertTrue(first.more());
        assertEquals(List.of(""), asked);

        now = now.plusSeconds(10);
        EventFeed tooSoon = calendar.load(MONTH);
        assertTrue(tooSoon.events().isEmpty());
        assertTrue(tooSoon.answered());
        assertTrue(tooSoon.more());
        assertEquals(1, asked.size());

        now = now.plusSeconds(25);
        EventFeed second = calendar.load(MONTH);
        assertEquals(List.of("", "?gtp=245710_list%253D2"), asked);
        assertEquals(LocalDate.of(2027, 2, 17), second.events().get(0).timing().date());
        // The second page reaches past the 35 days that are read ahead.
        assertFalse(second.more());

        now = now.plus(Duration.ofHours(1));
        assertTrue(calendar().load(MONTH).events().isEmpty());
        assertEquals(2, asked.size());

        now = now.plus(Duration.ofHours(12));
        calendar().load(MONTH);
        assertEquals(3, asked.size());
    }

    @Test
    void nothingIsAskedWhenEconomicFiguresAreNotWanted() {
        EventFeed feed = calendar().load(MONTH.ofKinds(Set.of(EventKind.EARNINGS_RELEASE)));
        assertTrue(feed.answered());
        assertTrue(asked.isEmpty());
    }
}
