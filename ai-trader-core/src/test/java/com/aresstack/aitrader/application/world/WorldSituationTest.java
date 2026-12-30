package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The dates of a country: figures, central banks and politics, from the calendar every window shares. */
class WorldSituationTest {
    private static final Instant NOW = Instant.parse("2026-12-29T17:14:00Z");
    private static final LocalDate TODAY = LocalDate.of(2026, 12, 29);

    private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    private final EventCalendar calendar = new EventCalendar(clock);
    private final List<EventQuery> asked = new ArrayList<>();

    private WorldSituation situation(Optional<EventCalendar> shared) {
        return new WorldSituation(clock, List.of(), HeadlinePlaces.bundled(), (index, sessions) -> Optional.empty(), since -> List.of(),
                () -> null, () -> shared);
    }

    private static MarketEvent event(EventKind kind, String country, int day, String title) {
        return MarketEvent.of(kind, EventSubject.country(country), EventTiming.us(TODAY.plusDays(day), MarketPhase.UNKNOWN), EventStatus.CONFIRMED,
                new EventSource("Test", "", NOW)).withDetails(new EventDetails.Economic(title, null, null, null));
    }

    private void source(MarketEvent... events) {
        calendar.addSource(new EventCalendarSource() {
            @Override public String name() {
                return "Test";
            }

            @Override public EventFeed load(EventQuery query) {
                asked.add(query);
                return EventFeed.of(List.of(events));
            }
        });
    }

    @Test void figuresCentralBanksAndPoliticsStandOnTheMapTheExchangesOwnDaysDoNot() {
        source(event(EventKind.POLITICS, "Euroraum", 3, "Sondergipfel"), event(EventKind.CENTRAL_BANK, "USA", 1, "Zinsentscheid der Fed"),
                event(EventKind.ECONOMIC_RELEASE, "Deutschland", 2, "Inflation"), event(EventKind.EXPIRY, "USA", 2, "Großer Verfallstag"));

        List<WorldSituation.Release> found = situation(Optional.of(calendar)).releases(TODAY, TODAY.plusDays(7)).releases();

        assertEquals(List.of(EventKind.CENTRAL_BANK, EventKind.ECONOMIC_RELEASE, EventKind.POLITICS), found.stream().map(release -> release.entry().kind()).toList());
        assertEquals(Set.of("US"), found.get(0).countries());
        assertEquals(WorldEvents.KINDS, asked.get(0).kinds(), "the sources are asked for all three");
        WorldEvents placed = WorldEvents.of(found);
        assertEquals(3, placed.total());
        assertEquals(1, placed.count("US"));
        assertEquals(2, placed.count("DE"), "its own date and that of the euro area");
        assertEquals("Sondergipfel", placed.of("FR").get(0).title());
    }

    @Test void theDatesOfACountryAreNamedInGermanAndTheOnesThatCountComeFirst() {
        source(event(EventKind.ECONOMIC_RELEASE, "USA", 1, "Redbook YoY"), event(EventKind.ECONOMIC_RELEASE, "USA", 2, "Inflation Rate YoY"),
                event(EventKind.ECONOMIC_RELEASE, "USA", 2, "Inflation Rate MoM"), event(EventKind.ECONOMIC_RELEASE, "USA", 3, "Non Farm Payrolls"));

        WorldEvents placed = WorldEvents.of(situation(Optional.of(calendar)).releases(TODAY, TODAY.plusDays(7)).releases());

        assertEquals(3, placed.count("US"), "the figures of one release are one date");
        assertEquals(List.of("US-Inflation", "US-Arbeitsmarktbericht"), placed.foremost("US", 2).stream().map(item -> item.title()).toList());
        assertEquals(3, placed.most());
    }

    @Test void whatTheCalendarHoldsIsThereWithoutAskingAnySource() {
        source(event(EventKind.CENTRAL_BANK, "USA", 1, "Zinsentscheid der Fed"));
        WorldSituation situation = situation(Optional.of(calendar));

        assertTrue(situation.knownReleases(TODAY, TODAY.plusDays(7)).releases().isEmpty());
        assertTrue(asked.isEmpty());
        situation.releases(TODAY, TODAY.plusDays(7));
        assertEquals(1, situation.knownReleases(TODAY, TODAY.plusDays(7)).releases().size());
        assertEquals(0, situation.knownReleases(TODAY.plusDays(2), TODAY.plusDays(7)).releases().size());
        assertEquals(1, asked.size());
    }

    @Test void withoutACalendarItSaysSo() {
        WorldSituation situation = situation(Optional.empty());
        assertFalse(situation.releases(TODAY, TODAY.plusDays(7)).calendar());
        assertFalse(situation.knownReleases(TODAY, TODAY.plusDays(7)).calendar());
    }
}
