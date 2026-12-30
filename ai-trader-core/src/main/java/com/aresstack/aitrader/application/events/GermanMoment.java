package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.events.MarketSession;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Objects;
import java.util.Optional;

/**
 * When a date happens in German time, as far as it is documented. A documented time is converted, which can
 * move it to the next day. "After the close" becomes "ab 22:00", because New York closes then; nothing more
 * exact is claimed. In the weeks in which the clocks of the two countries are changed at different times, the
 * hours move with them.
 *
 * @param day    day in Germany
 * @param time   documented time in Germany; null when none is documented
 * @param from   earliest time the part of the day allows; null when it is open to the front
 * @param until  latest time the part of the day allows; null when it is open to the end
 * @param slot   part of the trading evening
 * @param timing what the source says
 */
public record GermanMoment(LocalDate day, LocalTime time, LocalTime from, LocalTime until, DaySlot slot, EventTiming timing) {
    public static final ZoneId ZONE = MarketSession.BERLIN;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("H:mm");
    /** Between these times German venues and the issuers of warrants make prices. */
    private static final LocalTime FIRST_TRADES = LocalTime.of(8, 0), LAST_TRADES = LocalTime.of(22, 0);

    public GermanMoment {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(slot, "slot");
        Objects.requireNonNull(timing, "timing");
    }

    /** Empty when the source gives no unambiguous day. */
    public static Optional<GermanMoment> of(EventTiming timing) {
        if (timing == null || !timing.dated()) return Optional.empty();
        if (timing.exactTime() != null) {
            ZonedDateTime german = timing.exactIn(ZONE).orElseThrow();
            LocalTime time = german.toLocalTime();
            LocalDate day = german.toLocalDate();
            DaySlot slot = time.isBefore(open(day)) ? DaySlot.BEFORE_OPEN : time.isBefore(close(day)) ? DaySlot.SESSION : DaySlot.AFTER_CLOSE;
            return Optional.of(new GermanMoment(day, time, null, null, slot, timing));
        }
        LocalDate day = timing.date();
        MarketSession session = MarketSession.of(timing.marketZone()).orElse(null);
        if (session == null || timing.phase() == MarketPhase.UNKNOWN) return Optional.of(new GermanMoment(day, null, null, null, DaySlot.UNTIMED, timing));
        LocalTime opens = german(day, session.open(), session.zone());
        LocalTime closes = german(day, session.close(), session.zone());
        return Optional.of(switch (timing.phase()) {
            case BEFORE_OPEN -> new GermanMoment(day, null, null, opens, DaySlot.BEFORE_OPEN, timing);
            case DURING_SESSION -> new GermanMoment(day, null, opens, closes, DaySlot.SESSION, timing);
            // Xetra closes while New York trades: the price in the evening already knows the figures.
            default -> new GermanMoment(day, null, closes, null, closes.isBefore(close(day)) ? DaySlot.SESSION : DaySlot.AFTER_CLOSE, timing);
        });
    }

    /** When New York opens that day, in German time; 15:30 except for a few weeks a year. */
    public static LocalTime open(LocalDate day) {
        return german(day, MarketSession.US_EQUITIES.open(), MarketSession.NEW_YORK);
    }

    /** When New York closes that day, in German time; 22:00 except for a few weeks a year. */
    public static LocalTime close(LocalDate day) {
        return german(day, MarketSession.US_EQUITIES.close(), MarketSession.NEW_YORK);
    }

    private static LocalTime german(LocalDate day, LocalTime time, ZoneId zone) {
        return ZonedDateTime.of(day, time, zone).withZoneSameInstant(ZONE).toLocalTime();
    }

    public boolean exact() {
        return time != null;
    }

    /** Whether it can still come at this moment. A date without a time can until its day is over, one before the open until New York or Xetra opens. */
    public boolean ahead(Instant now) {
        LocalDateTime there = LocalDateTime.ofInstant(now, ZONE);
        LocalTime latest = time != null ? time : until;
        return latest == null ? !day.isBefore(there.toLocalDate()) : there.isBefore(day.atTime(latest));
    }

    /**
     * The first day on which a price has answered: the day itself while shares are traded after it, otherwise the next
     * trading day. The later one also counts for a date without a time, because most companies report after the close.
     */
    public LocalDate answered() {
        LocalDate first = slot == DaySlot.BEFORE_OPEN || slot == DaySlot.SESSION ? day : day.plusDays(1);
        TradingCalendar exchange = MarketSession.NEW_YORK.equals(timing.marketZone()) ? VenueCalendars.newYork() : VenueCalendars.of("ETR");
        return exchange.plusTradingDays(first, 0);
    }

    /**
     * Whether it comes while nobody here can trade: from 22:00 on, before 8:00, or before Xetra opens. Whoever holds a
     * security then finds the new price in the morning, and no stop order sells on the way.
     */
    public boolean overnight() {
        if (time != null) return time.isBefore(FIRST_TRADES) || !time.isBefore(LAST_TRADES);
        return from != null && until == null && !from.isBefore(LAST_TRADES) || from == null && until != null && !until.isAfter(MarketSession.XETRA.open());
    }

    /** For a narrow place: "14:30", "vor 15:30", "ab 22:00", "15:30–22:00"; empty without a time. */
    public String shortText() {
        if (time != null) return clock(time);
        if (from != null && until != null) return clock(from) + "–" + clock(until);
        return until != null ? "vor " + clock(until) : from != null ? "ab " + clock(from) : "";
    }

    /** For a sentence: "um 14:30 Uhr", "vor Börsenbeginn (bis 15:30 Uhr)", "nach Börsenschluss (ab 22:00 Uhr)"; empty without a time. */
    public String phrase() {
        if (time != null) return "um " + clock(time) + " Uhr";
        if (from != null && until != null) return "während des Handels (" + clock(from) + " bis " + clock(until) + " Uhr)";
        return until != null ? "vor Börsenbeginn (bis " + clock(until) + " Uhr)" : from != null ? "nach Börsenschluss (ab " + clock(from) + " Uhr)" : "";
    }

    /** The time at the place itself, e.g. "8:30 Uhr in New York"; empty when it is the German one or none is documented. */
    public String local() {
        if (time == null || timing.exactTime().equals(time)) return "";
        String zone = timing.marketZone().getId();
        String place = MarketSession.NEW_YORK.equals(timing.marketZone()) ? "New York"
                : zone.substring(zone.lastIndexOf('/') + 1).replace('_', ' ');
        return clock(timing.exactTime()) + " Uhr in " + place;
    }

    /** What to sort by inside a day: the time, or where the part of the day begins or ends. */
    LocalTime order() {
        return time != null ? time : from != null ? from : until != null ? until : LocalTime.MAX;
    }

    public static String clock(LocalTime time) {
        return TIME.format(time);
    }
}
