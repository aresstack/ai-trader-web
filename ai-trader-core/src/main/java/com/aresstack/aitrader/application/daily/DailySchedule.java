package com.aresstack.aitrader.application.daily;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.briefing.daily.DailyKind;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * When a report is due. A report belongs to a day the exchanges trade on, and it is made up for when the
 * program was not running at its time, as long as it still says something new.
 */
public final class DailySchedule {
    /** A report and the moment it is due. */
    public record Due(DailyKind kind, LocalDate day, Instant at) {
    }

    private final ZoneId zone;
    private final TradingCalendar frankfurt;
    private final TradingCalendar newYork;

    public DailySchedule(ZoneId zone) {
        this(zone, VenueCalendars.of("ETR"), VenueCalendars.newYork());
    }

    DailySchedule(ZoneId zone, TradingCalendar frankfurt, TradingCalendar newYork) {
        this.zone = zone;
        this.frankfurt = frankfurt;
        this.newYork = newYork;
    }

    /** The zone all days and times are meant in. */
    public ZoneId zone() {
        return zone;
    }

    /** Whether a report of this kind makes sense on that day. */
    public boolean belongsTo(DailyKind kind, LocalDate day) {
        return switch (kind) {
            case MORNING, EVENING -> frankfurt.tradingDay(day) || newYork.tradingDay(day);
            case BEFORE_NEW_YORK -> newYork.tradingDay(day);
            case WEEK -> day.getDayOfWeek() == DayOfWeek.SATURDAY;
        };
    }

    /**
     * The report that fits a moment: what somebody wants who just asks for "the report". While New York rests nothing opens in
     * the afternoon, and on a holiday of both exchanges nothing closes either; then the morning's report is the right one until
     * the next is due. By itself none comes on a day without trading, but whoever asks gets one.
     */
    public DailyKind fitting(Instant moment) {
        ZonedDateTime here = moment.atZone(zone);
        DailyKind kind = DailyKind.at(here.toLocalDate(), here.toLocalTime());
        return kind == DailyKind.WEEK || belongsTo(kind, here.toLocalDate()) ? kind : DailyKind.MORNING;
    }

    /**
     * The moment a report is due on a day. The user's time is meant for the usual opening at 15:30; in the weeks
     * in which only one side of the Atlantic has changed its clocks the report before New York moves with it.
     */
    public Instant at(DailyKind kind, LocalDate day, LocalTime time) {
        ZonedDateTime due = day.atTime(time).atZone(zone);
        if (kind != DailyKind.BEFORE_NEW_YORK || !zone.equals(VenueCalendars.BERLIN)) return due.toInstant();
        return due.plus(Duration.between(MarketHours.USUAL_OPENING, MarketHours.opening(day, zone))).toInstant();
    }

    /** Until when a report that was missed is still worth writing. */
    private Instant until(DailyKind kind, LocalDate day, Instant at) {
        ZonedDateTime end = switch (kind) {
            case MORNING -> day.atTime(12, 0).atZone(zone);
            case BEFORE_NEW_YORK -> at.plus(Duration.ofMinutes(90)).atZone(zone);
            case EVENING -> day.plusDays(1).atStartOfDay(zone);
            case WEEK -> day.plusDays(2).atStartOfDay(zone);
        };
        return end.toInstant().isAfter(at) ? end.toInstant() : at.plus(Duration.ofMinutes(30));
    }

    /**
     * The report that is due now and not there yet.
     *
     * @param there whether a report has already been written since it became due
     */
    public Optional<Due> due(Instant now, DailySettings settings, Predicate<Due> there) {
        if (settings.automatic() == DailySettings.Automatic.OFF) return Optional.empty();
        LocalDate today = now.atZone(zone).toLocalDate();
        // The latest one first: whoever starts the program in the evening does not want the morning's report.
        Due found = null;
        for (LocalDate day : new LocalDate[] {today, today.minusDays(1)}) {
            for (DailyKind kind : DailyKind.values()) {
                DailySettings.Slot slot = settings.slot(kind);
                if (!slot.on() || !belongsTo(kind, day)) continue;
                Instant at = at(kind, day, slot.time());
                Due due = new Due(kind, day, at);
                if (at.isAfter(now) || !now.isBefore(until(kind, day, at)) || there.test(due)) continue;
                if (found == null || at.isAfter(found.at())) found = due;
            }
        }
        return Optional.ofNullable(found);
    }

    /** The next report that will come by itself; empty while none does. */
    public Optional<Due> next(Instant now, DailySettings settings) {
        if (settings.automatic() == DailySettings.Automatic.OFF) return Optional.empty();
        LocalDate today = now.atZone(zone).toLocalDate();
        for (int ahead = 0; ahead < 14; ahead++) {
            LocalDate day = today.plusDays(ahead);
            Due next = null;
            for (DailyKind kind : DailyKind.values()) {
                DailySettings.Slot slot = settings.slot(kind);
                if (!slot.on() || !belongsTo(kind, day)) continue;
                Instant at = at(kind, day, slot.time());
                if (at.isAfter(now) && (next == null || at.isBefore(next.at()))) next = new Due(kind, day, at);
            }
            if (next != null) return Optional.of(next);
        }
        return Optional.empty();
    }
}
