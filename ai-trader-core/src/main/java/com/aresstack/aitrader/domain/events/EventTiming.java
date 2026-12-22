package com.aresstack.aitrader.domain.events;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Optional;

/**
 * When an event happens, exactly as far as it is documented. Nothing is filled in: without a
 * documented time {@link #exactTime} stays null and no instant is invented; a date whose year the
 * source leaves open stays null and only the source's text is kept.
 *
 * @param date       day in the market's zone; null when the source gives no unambiguous day
 * @param phase      part of the trading day
 * @param marketZone zone the date and time are meant in, e.g. America/New_York for US companies
 * @param exactTime  documented local time in {@code marketZone}; null when none is documented
 * @param rawText    the source's own wording, e.g. "Dec 22/b"; kept for display
 */
public record EventTiming(LocalDate date, MarketPhase phase, ZoneId marketZone, LocalTime exactTime, String rawText) {
    public EventTiming {
        phase = phase == null ? MarketPhase.UNKNOWN : phase;
        marketZone = marketZone == null ? MarketSession.NEW_YORK : marketZone;
        rawText = rawText == null ? "" : rawText.strip();
        if (date == null) exactTime = null;
    }

    /** A day in the given market zone with a market phase and no documented time. */
    public static EventTiming on(LocalDate date, MarketPhase phase, ZoneId marketZone) {
        return new EventTiming(date, phase, marketZone, null, "");
    }

    /** A US event (America/New_York) on a day with a market phase. */
    public static EventTiming us(LocalDate date, MarketPhase phase) {
        return new EventTiming(date, phase, MarketSession.NEW_YORK, null, "");
    }

    /** A documented local time; the phase follows from the market's regular session when it is known. */
    public static EventTiming at(LocalDate date, LocalTime time, ZoneId marketZone) {
        MarketPhase phase = MarketSession.of(marketZone).map(session -> time.isBefore(session.open()) ? MarketPhase.BEFORE_OPEN
                : time.isBefore(session.close()) ? MarketPhase.DURING_SESSION : MarketPhase.AFTER_CLOSE).orElse(MarketPhase.UNKNOWN);
        return new EventTiming(date, phase, marketZone, time, "");
    }

    /** Only the source's wording, when no unambiguous day can be read from it. */
    public static EventTiming undated(String rawText) {
        return new EventTiming(null, MarketPhase.UNKNOWN, null, null, rawText);
    }

    public EventTiming withRawText(String text) {
        return new EventTiming(date, phase, marketZone, exactTime, text);
    }

    public EventTiming withPhase(MarketPhase newPhase) {
        return new EventTiming(date, newPhase, marketZone, exactTime, rawText);
    }

    public boolean dated() {
        return date != null;
    }

    /** The documented instant; empty without a documented time. */
    public Optional<ZonedDateTime> exactAt() {
        return date == null || exactTime == null ? Optional.empty() : Optional.of(ZonedDateTime.of(date, exactTime, marketZone));
    }

    /** The documented instant in another zone, e.g. Europe/Berlin; empty without a documented time. */
    public Optional<ZonedDateTime> exactIn(ZoneId zone) {
        return exactAt().map(time -> time.withZoneSameInstant(zone));
    }

    /**
     * The span in which the event happens. With a documented time it is that instant. With a market
     * phase it is the part of the day the phase allows, using the market's regular session; without a
     * known session or phase it is the whole day. Empty without a date.
     */
    public Optional<EventWindow> window() {
        if (date == null) return Optional.empty();
        if (exactTime != null) {
            var instant = ZonedDateTime.of(date, exactTime, marketZone).toInstant();
            return Optional.of(new EventWindow(instant, instant));
        }
        var dayStart = date.atStartOfDay(marketZone).toInstant();
        var dayEnd = date.plusDays(1).atStartOfDay(marketZone).toInstant();
        var session = MarketSession.of(marketZone);
        if (session.isEmpty() || !phase.known()) return Optional.of(new EventWindow(dayStart, dayEnd));
        var open = ZonedDateTime.of(date, session.get().open(), marketZone).toInstant();
        var close = ZonedDateTime.of(date, session.get().close(), marketZone).toInstant();
        return Optional.of(switch (phase) {
            case BEFORE_OPEN -> new EventWindow(dayStart, open);
            case DURING_SESSION -> new EventWindow(open, close);
            default -> new EventWindow(close, dayEnd);
        });
    }

    /** Same day, phase, zone and time; the wording of the source does not count. */
    public boolean sameMoment(EventTiming other) {
        return other != null && java.util.Objects.equals(date, other.date) && phase == other.phase
                && java.util.Objects.equals(exactTime, other.exactTime) && (date == null || marketZone.equals(other.marketZone));
    }
}
