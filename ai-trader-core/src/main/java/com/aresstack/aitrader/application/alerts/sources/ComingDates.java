package com.aresstack.aitrader.application.alerts.sources;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.product.ProductLinks;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition;
import com.aresstack.aitrader.domain.alerts.conditions.DateCondition.Due;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.product.ProductLink;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * The dates that count for whoever holds a security: those of the company from the event calendar and, for a
 * warrant or a knock-out, its own last day. A product takes the dates of what moves it. Also those that have
 * passed: the program may have been off that day.
 */
public final class ComingDates implements DateCondition.Dates {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final Supplier<Optional<EventCalendar>> calendar;
    private final Supplier<ProductLinks> links;
    private final ZoneId zone;

    /** @param zone in which times of the day are named to the user */
    public ComingDates(Supplier<Optional<EventCalendar>> calendar, Supplier<ProductLinks> links, ZoneId zone) {
        this.calendar = Objects.requireNonNull(calendar, "calendar");
        this.links = Objects.requireNonNull(links, "links");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    @Override public List<Due> dates(Instrument instrument) {
        if (instrument == null) return List.of();
        ProductLink link = links.get().find(instrument);
        List<Due> dates = new ArrayList<>();
        String isin = link.subject().isin();
        if (!isin.isBlank()) {
            calendar.get().ifPresent(events -> {
                LocalDate today = LocalDate.ofInstant(events.clock().instant(), zone);
                for (CalendarEntry entry : events.eventsOf(EventSubject.ofIsin(isin))) due(entry, today).ifPresent(dates::add);
            });
        }
        link.lastDay().ifPresent(day -> dates.add(new Due(DateCondition.EXPIRY, day,
                link.lastTradingDay().isPresent() ? "letzter Handelstag" : "Verfall", "")));
        return dates;
    }

    private Optional<Due> due(CalendarEntry entry, LocalDate today) {
        EventTiming timing = entry.timing();
        if (!timing.dated() || entry.status() == EventStatus.WITHDRAWN) return Optional.empty();
        // Nobody knows whether what was only guessed has happened.
        if (entry.status() == EventStatus.ESTIMATED && timing.date().isBefore(today)) return Optional.empty();
        String what = switch (entry.kind()) {
            case EARNINGS_RELEASE -> DateCondition.EARNINGS;
            case EX_DIVIDEND -> DateCondition.DIVIDEND;
            case GENERAL_MEETING -> DateCondition.MEETING;
            default -> "";
        };
        if (what.isEmpty()) return Optional.empty();
        String hint = when(timing);
        if (entry.status() == EventStatus.ESTIMATED) hint = hint.isEmpty() ? "geschätzter Termin" : hint + ", geschätzter Termin";
        String label = what.equals(DateCondition.DIVIDEND) ? "ohne Dividende" : entry.kind().label();
        return Optional.of(new Due(what, timing.date(), label, hint));
    }

    private String when(EventTiming timing) {
        Optional<ZonedDateTime> exact = timing.exactIn(zone);
        if (exact.isPresent()) return "um " + TIME.format(exact.get()) + " Uhr";
        return switch (timing.phase()) {
            case BEFORE_OPEN -> "vor Börsenbeginn";
            case AFTER_CLOSE -> "nach Börsenschluss";
            default -> "";
        };
    }
}
