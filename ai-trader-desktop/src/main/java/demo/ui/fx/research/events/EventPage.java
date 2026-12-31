package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarSelection;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.ExchangeDay;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.MarketScope;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * The part of the calendar a window shows. Made on a worker from what the calendar holds, then painted as it is.
 *
 * @param from   first day shown
 * @param to     last day shown
 * @param days   the days with their chosen dates; a weekend only when something happens on it
 * @param chosen every chosen date in the order of time
 * @param scope  the country and the line of business the dates are narrowed to, as far as that holds for the selection
 * @param within everything in the span that belongs to it, for what the selection leaves out
 * @param all    everything in the span
 */
record EventPage(EventChoices.Layout layout, CalendarSelection selection, LocalDate today, LocalDate from, LocalDate to, List<Day> days,
                 List<CalendarItem> chosen, MarketScope scope, List<CalendarItem> within, List<CalendarItem> all) {
    /** Weeks the list looks ahead: long enough to see the next report of most own values. */
    static final int LIST_WEEKS = 5;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.GERMAN);

    /**
     * @param abroad cities of other exchanges that stay closed, whatever is chosen
     * @param items  the important ones first
     */
    record Day(LocalDate day, ExchangeDay exchange, List<String> abroad, List<CalendarItem> items) {
        boolean weekend() {
            return day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
        }
    }

    /** The first day of the week or month around a day. On a weekend the week that has ended says nothing any more. */
    static LocalDate start(EventChoices.Layout layout, LocalDate around) {
        return switch (layout) {
            case WEEK, LIST -> around.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
            case MONTH -> around.withDayOfMonth(1);
        };
    }

    /** What to open with: the running week, from Saturday on the coming one. */
    static LocalDate opening(LocalDate today) {
        return today.getDayOfWeek().getValue() >= DayOfWeek.SATURDAY.getValue() ? today.with(TemporalAdjusters.next(DayOfWeek.MONDAY)) : today;
    }

    /** First and last day of what is shown. */
    record Span(LocalDate from, LocalDate to) {
    }

    /** @param start as {@link #start} gives it */
    static Span span(EventChoices.Layout layout, LocalDate start) {
        return new Span(start, switch (layout) {
            case WEEK -> start.plusDays(6);
            case LIST -> start.plusWeeks(LIST_WEEKS).minusDays(1);
            case MONTH -> start.plusMonths(1).minusDays(1);
        });
    }

    static LocalDate step(EventChoices.Layout layout, LocalDate start, int steps) {
        return layout == EventChoices.Layout.MONTH ? start.plusMonths(steps) : start.plusWeeks(steps);
    }

    /** The days of the whole world. */
    static EventPage of(EventChoices.Layout layout, CalendarSelection selection, LocalDate today, Span span, List<CalendarItem> all) {
        return of(layout, selection, today, span, MarketScope.ALL, all, all);
    }

    /** @param within those of all the dates that belong to the scope */
    static EventPage of(EventChoices.Layout layout, CalendarSelection selection, LocalDate today, Span span, MarketScope scope, List<CalendarItem> within, List<CalendarItem> all) {
        LocalDate from = span.from(), to = span.to();
        List<CalendarItem> chosen = within.stream().filter(selection::shows).toList();
        Map<LocalDate, List<CalendarItem>> byDay = chosen.stream().collect(Collectors.groupingBy(CalendarItem::day));
        List<Day> days = new ArrayList<>();
        for (int index = 0; index <= ChronoUnit.DAYS.between(from, to); index++) {
            LocalDate day = from.plusDays(index);
            List<CalendarItem> items = byDay.getOrDefault(day, List.of()).stream().sorted(CalendarItems.BY_IMPORTANCE).toList();
            List<String> abroad = all.stream().filter(item -> item.day().equals(day)).flatMap(item -> CalendarText.closedCities(item).stream()).distinct().toList();
            Day entry = new Day(day, ExchangeDay.of(day, VenueCalendars.newYork(), VenueCalendars.of("ETR")), abroad, items);
            if (!entry.weekend() || !items.isEmpty()) days.add(entry);
        }
        return new EventPage(layout, selection, today, from, to, List.copyOf(days), chosen, scope, List.copyOf(within), List.copyOf(all));
    }

    boolean contains(LocalDate day) {
        return !day.isBefore(from) && !day.isAfter(to);
    }

    /** "5. – 9. Januar", "29. Dezember – 2. Januar" for a week, "Januar 2027" for a month. */
    static String text(EventChoices.Layout layout, Span span, LocalDate today) {
        if (layout == EventChoices.Layout.MONTH) return MONTH.format(span.from());
        // A week ends with its last trading day; what happens on a weekend is shown all the same.
        LocalDate last = layout == EventChoices.Layout.WEEK ? span.from().plusDays(4) : span.to();
        String end = BriefingText.day(last, today);
        return span.from().getMonth() == last.getMonth() ? span.from().getDayOfMonth() + ". – " + end : BriefingText.day(span.from(), today) + " – " + end;
    }
}
