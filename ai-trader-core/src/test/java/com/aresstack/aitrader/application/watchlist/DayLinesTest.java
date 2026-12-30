package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.HistoryRequest;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;

import static com.aresstack.aitrader.application.watchlist.Watching.BERLIN;
import static com.aresstack.aitrader.application.watchlist.Watching.EVENING;
import static com.aresstack.aitrader.application.watchlist.Watching.NEW_YORK;
import static com.aresstack.aitrader.application.watchlist.Watching.TODAY;
import static com.aresstack.aitrader.application.watchlist.Watching.d;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DayLinesTest {
    private static final ZoneId MARKET = ZoneId.of("America/New_York");

    private final Instant[] now = {EVENING.toInstant()};
    private final Clock clock = new Clock() {
        @Override public ZoneId getZone() { return BERLIN; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now[0]; }
    };
    private final List<HistoryRequest> requests = new ArrayList<>();
    private List<Candle> candles = List.of(candle(9, 30, "100"), candle(9, 35, "101"), candle(12, 25, "99"));
    private final DayLines lines = new DayLines((listing, request) -> {
        requests.add(request);
        return candles;
    }, clock, Runnable::run, Duration.ZERO);

    private static Candle candle(int hour, int minute, String close) {
        Instant time = ZonedDateTime.of(TODAY, LocalTime.of(hour, minute), MARKET).toInstant();
        return new Candle(time, d(close), d(close), d(close), d(close), 100L);
    }

    @Test void aDayThatIsHalfOverFillsHalfOfTheLine() {
        lines.want(List.of(NEW_YORK));
        DayLines.Line line = lines.of(NEW_YORK).orElseThrow();
        assertEquals(TODAY, line.day());
        assertEquals(List.of(d("100"), d("101"), d("99")), line.prices());
        assertEquals(0, line.places().getFirst());
        assertEquals(175.0 / 390, line.places().getLast(), 1e-9, "12:25 of a session from 9:30 to 16:00");
        lines.want(List.of(NEW_YORK));
        assertEquals(1, requests.size());
    }

    @Test void newPricesGoOnWithTheLine() {
        lines.want(List.of(NEW_YORK));
        Instant last = candles.getLast().time();
        lines.price(NEW_YORK, d("98"), last.plusSeconds(60));
        assertEquals(List.of(d("100"), d("101"), d("98")), lines.of(NEW_YORK).orElseThrow().prices(), "within the same five minutes");
        lines.price(NEW_YORK, d("97"), last.plusSeconds(400));
        assertEquals(4, lines.of(NEW_YORK).orElseThrow().prices().size());
        lines.price(NEW_YORK, d("1"), last.minusSeconds(60));
        assertEquals(d("97"), lines.of(NEW_YORK).orElseThrow().prices().getLast(), "no older prices");
    }

    @Test void theOldDayStaysUntilTheNewOneIsALine() {
        lines.want(List.of(NEW_YORK));
        Instant opening = candles.getFirst().time().plus(Duration.ofDays(1));
        lines.price(NEW_YORK, d("102"), opening);
        assertEquals(TODAY, lines.of(NEW_YORK).orElseThrow().day(), "one price is no line yet");
        lines.price(NEW_YORK, d("103"), opening.plusSeconds(3));
        DayLines.Line line = lines.of(NEW_YORK).orElseThrow();
        assertEquals(TODAY.plusDays(1), line.day());
        assertEquals(List.of(d("102"), d("103")), line.prices(), "written from its beginning");
        assertEquals(0, line.places().getFirst());
        lines.price(NEW_YORK, d("104"), opening.plusSeconds(5));
        assertEquals(List.of(d("102"), d("104")), lines.of(NEW_YORK).orElseThrow().prices());
        lines.price(NEW_YORK, d("105"), opening.plusSeconds(400));
        assertEquals(3, lines.of(NEW_YORK).orElseThrow().prices().size());
    }

    @Test void beforeTheOpeningTheLastTradingDayIsRead() {
        // Early in the morning, a day later: nobody has traded yet.
        now[0] = EVENING.plusDays(1).withHour(10).toInstant();
        lines.want(List.of(NEW_YORK));
        assertEquals(1, requests.size(), "the day before is part of the first question");
        assertEquals(TODAY, lines.of(NEW_YORK).orElseThrow().day());
        assertEquals(3, lines.of(NEW_YORK).orElseThrow().prices().size());
    }

    @Test void aNewDayAndALostConnectionStartItAnew() {
        lines.want(List.of(NEW_YORK));
        lines.online(false);
        lines.online(true);
        lines.want(List.of(NEW_YORK));
        assertEquals(2, requests.size());
        now[0] = EVENING.plusDays(1).toInstant();
        lines.want(List.of(NEW_YORK));
        assertEquals(3, requests.size());
        assertTrue(lines.of(NEW_YORK).isPresent());
    }
}
