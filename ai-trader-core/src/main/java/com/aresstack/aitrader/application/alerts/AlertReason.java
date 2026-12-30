package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryTimes;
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
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.util.Collection;
import java.util.Comparator;
import java.util.Locale;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * What is known about a price that moves today. From the event calendar: figures published since the last close, or a
 * dividend that the share is traded without from today on; only what has certainly happened already is named. From the
 * news: what was reported on the company since then, in the words of its publisher.
 *
 * @param text     behind the price on a card: "nach den Zahlen von heute Morgen"
 * @param spoken   at the end of a spoken sentence: "seit den Zahlen von heute Morgen"
 * @param label    in front of the headline: "06:35 gemeldet"
 * @param headline as its publisher wrote it, maybe in another language; empty without a report
 */
public record AlertReason(String text, String spoken, String label, String headline) {
    public static final AlertReason NONE = new AlertReason("", "", "", "");

    private AlertReason(String text, String spoken) {
        this(text, spoken, "", "");
    }

    /** The same with a report beside it: what the calendar only dates, the headline puts into words. */
    public AlertReason with(AlertReason report) {
        return text.isEmpty() ? report : new AlertReason(text, spoken, report.label, report.headline);
    }

    /**
     * The headline on a line of its own: "06:35 gemeldet: Demo Chemie senkt die Prognose"; empty without one.
     *
     * @param german what the user reads instead of a foreign headline
     */
    public String line(UnaryOperator<String> german) {
        return headline.isEmpty() ? "" : label + ": " + german.apply(headline);
    }

    /**
     * The weightiest report on the company itself since the last close. That it is the reason is not said, only that it was
     * reported.
     *
     * @param since when the venue last closed
     */
    public static AlertReason of(Collection<NewsStory> stories, Instrument instrument, Instant since, Instant now, ZoneId zone) {
        if (instrument == null) return NONE;
        return stories.stream().filter(story -> story.important() && !story.time().isBefore(since) && !story.time().isAfter(now)
                        && story.about(instrument.id(), instrument.isin()))
                .max(Comparator.comparingInt(NewsStory::weight).thenComparing(NewsStory::time))
                .map(story -> new AlertReason("", "dazu gibt es eine Meldung", StoryTimes.brief(story.time(), story.lead().precision(), now, zone)
                        + (story.rumour() ? " als Gerücht gemeldet" : " gemeldet"), story.title())).orElse(NONE);
    }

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
