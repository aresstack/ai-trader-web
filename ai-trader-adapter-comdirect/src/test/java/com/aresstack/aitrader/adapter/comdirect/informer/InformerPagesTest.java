package com.aresstack.aitrader.adapter.comdirect.informer;

import com.aresstack.aitrader.application.research.ResearchServices;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class InformerPagesTest {
    private static final URI NEWS = URI.create("https://www.comdirect.de/inf/news/index.html");
    private static final URI DATES = URI.create("https://www.comdirect.de/inf/boersentermine/deutschland.html");
    private Instant now = Instant.parse("2026-12-30T08:00:00Z");
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    };
    private final List<URI> asked = new ArrayList<>();
    private final List<Duration> pauses = new ArrayList<>();
    private int status = 200;
    private IOException trouble;

    private final InformerPages pages = new InformerPages(address -> {
        if (trouble != null) throw trouble;
        asked.add(address);
        return new InformerPages.Page(status, "Seite", address);
    }, clock, pauses::add);

    @Test
    void twoRequestsAreTwoSecondsApartWhoeverAsks() {
        assertEquals("Seite", pages.read(NEWS).body());
        assertTrue(pauses.isEmpty());

        now = now.plusMillis(500);
        pages.read(DATES);
        assertEquals(List.of(Duration.ofMillis(1500)), pauses);

        now = now.plusSeconds(30);
        pages.read(NEWS);
        assertEquals(1, pauses.size());
        // The clock of the computer was set back by an hour.
        now = now.minusSeconds(3600);
        pages.read(NEWS);
        assertEquals(InformerPages.PAUSE, pauses.get(1));
    }

    @Test
    void aRefusalLetsEverybodyRest() {
        status = 403;
        assertTrue(assertThrows(InformerPages.Refused.class, () -> pages.read(NEWS)).getMessage().contains("403"));
        status = 200;
        assertTrue(assertThrows(InformerPages.Refused.class, () -> pages.read(DATES)).getMessage().contains("30 Minuten"));
        assertEquals(1, asked.size());

        now = now.plus(InformerPages.REST);
        assertTrue(pages.read(DATES).found());
    }

    @Test
    void anotherStatusIsHandedOnAndConcernsThisPageOnly() {
        status = 404;
        assertFalse(pages.read(NEWS).found());
        status = 200;
        assertTrue(pages.read(DATES).found());
    }

    @Test
    void withoutAConnectionTheReasonIsSaidInGerman() {
        trouble = new ConnectException("Connection refused");
        String said = assertThrows(IllegalStateException.class, () -> pages.read(NEWS)).getMessage();
        assertEquals("comdirect ist nicht erreichbar (die Verbindung wurde nicht angenommen).", said);
    }

    @Test
    void theProgramHasOneReaderForAll() {
        ResearchServices services = new ResearchServices();
        assertSame(InformerPages.of(services, clock), InformerPages.of(services, clock));
    }
}
