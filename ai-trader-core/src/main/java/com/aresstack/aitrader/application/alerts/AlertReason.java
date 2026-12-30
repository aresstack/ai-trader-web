package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.Locale;
import java.util.Optional;

/**
 * What the event calendar knows about a price that moves today: figures published since the last close, or a
 * dividend that the share is traded without from today on. Only what has certainly happened already is named.
 *
 * @param text   behind the price on a card: "nach den Zahlen von heute Morgen"
 * @param spoken at the end of a spoken sentence: "seit den Zahlen von heute Morgen"
 */
public record AlertReason(String text, String spoken) {
    public static final AlertReason NONE = new AlertReason("", "");

    /** @param calendar may be null */
    public static AlertReason of(EventCalendar calendar, Instrument instrument, Instant now) {
        if (calendar == null || instrument == null || instrument.isin().isEmpty()) return NONE;
        AlertReason dividend = NONE;
        for (CalendarEntry entry : calendar.eventsOf(EventSubject.ofIsin(instrument.isin()))) {
            if (entry.kind() == EventKind.EARNINGS_RELEASE) {
                Optional<String> when = published(entry, now);
                if (when.isPresent()) return new AlertReason("nach den Zahlen von " + when.get(), "seit den Zahlen von " + when.get());
            } else if (entry.kind() == EventKind.EX_DIVIDEND && entry.when(now) == CalendarEntry.When.TODAY) {
                dividend = new AlertReason("heute ohne Dividende gehandelt", "heute wird ohne Dividende gehandelt");
            }
        }
        return dividend;
    }

    /** "heute Morgen", "gestern Abend", "Freitagabend"; empty when they are not out yet or were known at the last close. */
    private static Optional<String> published(CalendarEntry entry, Instant now) {
        EventTiming timing = entry.timing();
        if (!timing.dated()) return Optional.empty();
        boolean reported = entry.details() instanceof EventDetails.Earnings figures && figures.epsActual() != null;
        // A date somebody worked out from earlier years says nothing about today.
        if (!reported && (entry.status() == EventStatus.ESTIMATED || entry.status() == EventStatus.WITHDRAWN)) return Optional.empty();
        LocalDate today = now.atZone(timing.marketZone()).toLocalDate();
        boolean out = reported || timing.window().map(window -> !window.latest().isAfter(now)).orElse(false);
        if (timing.date().equals(today)) {
            if (!out) return Optional.empty();
            return Optional.of(timing.phase() == MarketPhase.BEFORE_OPEN ? "heute Morgen" : "heute");
        }
        if (timing.phase() != MarketPhase.AFTER_CLOSE || !timing.date().equals(tradingDayBefore(today))) return Optional.empty();
        return Optional.of(timing.date().equals(today.minusDays(1)) ? "gestern Abend"
                : timing.date().getDayOfWeek().getDisplayName(TextStyle.FULL, Locale.GERMAN) + "abend");
    }

    private static LocalDate tradingDayBefore(LocalDate day) {
        LocalDate before = day.minusDays(1);
        while (before.getDayOfWeek() == DayOfWeek.SATURDAY || before.getDayOfWeek() == DayOfWeek.SUNDAY) before = before.minusDays(1);
        return before;
    }
}
