package com.aresstack.aitrader.application.briefing;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.MarketPhase;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * The next dates of one company: its figures, its dividend, its general meeting. When nobody announced the
 * next report yet, its day is estimated from the company's own rhythm and says so.
 *
 * @param dates nearest first, at most one of each kind
 */
public record UpcomingDates(List<Date> dates) {
    private static final List<EventKind> KINDS = List.of(EventKind.EARNINGS_RELEASE, EventKind.EX_DIVIDEND, EventKind.DIVIDEND_PAYMENT, EventKind.GENERAL_MEETING);
    private static final int ONE_YEAR = 364;

    /**
     * @param phase     part of the day; {@link MarketPhase#UNKNOWN} when not stated
     * @param estimated true when no source confirmed the day
     * @param detail    amount or expectation in words; empty when unknown
     */
    public record Date(EventKind kind, LocalDate day, MarketPhase phase, boolean estimated, String detail) {
        public Date {
            phase = phase == null ? MarketPhase.UNKNOWN : phase;
            detail = detail == null ? "" : detail;
        }

        /** The day in words, e.g. "28. Januar, nach Handelsschluss" or "voraussichtlich um den 28. Januar". */
        public String when(LocalDate today) {
            String text = BriefingText.day(day, today);
            if (estimated) return "voraussichtlich um den " + text;
            return phase.known() ? text + ", " + phase.label() : text;
        }
    }

    public UpcomingDates {
        dates = dates == null ? List.of() : List.copyOf(dates);
    }

    /**
     * @param entries calendar entries of the company, past ones are ignored
     * @param past    its former reports, newest first, for the estimate
     */
    public static UpcomingDates of(Collection<CalendarEntry> entries, List<ReportReactions.Release> past, LocalDate today) {
        Map<EventKind, Date> next = new EnumMap<>(EventKind.class);
        for (CalendarEntry entry : entries) {
            if (!KINDS.contains(entry.kind()) || !entry.timing().dated() || entry.timing().date().isBefore(today)) continue;
            Date date = new Date(entry.kind(), entry.timing().date(), entry.timing().phase(), entry.status() == EventStatus.ESTIMATED, detail(entry.details()));
            next.merge(entry.kind(), date, (one, other) -> other.day().isBefore(one.day()) ? other : one);
        }
        if (!next.containsKey(EventKind.EARNINGS_RELEASE)) {
            estimate(past, today).ifPresent(date -> next.put(EventKind.EARNINGS_RELEASE, date));
        }
        // The payment follows the ex day; on its own it is worth a line, next to it it is not.
        if (next.containsKey(EventKind.EX_DIVIDEND)) next.remove(EventKind.DIVIDEND_PAYMENT);
        List<Date> dates = new ArrayList<>(next.values());
        dates.sort(Comparator.comparing(Date::day));
        return new UpcomingDates(dates);
    }

    private static String detail(EventDetails details) {
        return switch (details) {
            case EventDetails.Dividend dividend when dividend.amount() != null -> BriefingText.price(dividend.amount(), dividend.currency()) + " je Aktie";
            case EventDetails.Earnings earnings when earnings.epsEstimate() != null ->
                    "erwartet: " + BriefingText.price(earnings.epsEstimate(), earnings.currency()) + " Gewinn je Aktie";
            default -> "";
        };
    }

    /**
     * Companies report in the same week every year. The report of a year ago therefore names the week of the
     * next one; without it the distance of the last two reports does, as long as it looks like a quarter.
     */
    static Optional<Date> estimate(List<ReportReactions.Release> past, LocalDate today) {
        if (past.size() < 2) return Optional.empty();
        LocalDate last = past.get(0).date();
        LocalDate day = null;
        for (ReportReactions.Release release : past) {
            LocalDate again = release.date().plusDays(ONE_YEAR);
            // The oldest report whose anniversary is still ahead, and clearly after the last one.
            if (!again.isBefore(today) && ChronoUnit.DAYS.between(last, again) >= 45) day = again;
        }
        if (day == null || ChronoUnit.DAYS.between(today, day) > 120) {
            long distance = ChronoUnit.DAYS.between(past.get(1).date(), last);
            if (distance < 60 || distance > 200) return day == null ? Optional.empty() : Optional.of(estimated(day, past));
            LocalDate following = last.plusDays(distance);
            if (following.isBefore(today)) return day == null ? Optional.empty() : Optional.of(estimated(day, past));
            if (day == null || following.isBefore(day)) day = following;
        }
        return Optional.of(estimated(day, past));
    }

    private static Date estimated(LocalDate day, List<ReportReactions.Release> past) {
        LocalDate working = day;
        while (working.getDayOfWeek() == DayOfWeek.SATURDAY || working.getDayOfWeek() == DayOfWeek.SUNDAY) working = working.plusDays(1);
        return new Date(EventKind.EARNINGS_RELEASE, working, past.get(0).phase(), true, "");
    }

    public Optional<Date> of(EventKind kind) {
        return dates.stream().filter(date -> date.kind() == kind).findFirst();
    }

    public boolean isEmpty() {
        return dates.isEmpty();
    }
}
