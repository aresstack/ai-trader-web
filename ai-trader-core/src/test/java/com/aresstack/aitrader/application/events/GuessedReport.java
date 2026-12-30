package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/** A report nobody has announced, for tests of whoever tells about it. */
public final class GuessedReport {
    private GuessedReport() {
    }

    /** @param first the day that was reckoned with at first; it stays when the report is late and {@code day} moves along with today */
    public static UpcomingEvent of(LocalDate day, LocalDate first, double usual) {
        EventSource source = EventSource.of(ReportForecast.SOURCE, Instant.EPOCH);
        CalendarEntry entry = new CalendarEntry("expected|DMU", EventKind.EARNINGS_RELEASE, EventSubject.ofSymbol("DMU"), EventTiming.us(day, MarketPhase.UNKNOWN),
                EventStatus.ESTIMATED, source, "", List.of(source), "", "", EventDetails.NONE, EventTiming.us(first, MarketPhase.UNKNOWN), null, 0, Instant.EPOCH);
        return new UpcomingEvent(UpcomingEvent.Type.REPORT, day, GermanMoment.of(entry.timing()), true, "Quartalszahlen", "Quartalszahlen voraussichtlich.",
                usual <= 0 ? OptionalDouble.empty() : OptionalDouble.of(usual), Optional.of(entry));
    }
}
