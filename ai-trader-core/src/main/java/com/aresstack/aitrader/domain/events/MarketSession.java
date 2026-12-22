package com.aresstack.aitrader.domain.events;

import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Regular trading hours of a market in its own time zone. Used to turn "before the open" into a
 * span of time; shortened sessions are not modelled, so a span may be wider than reality, never narrower
 * on the side that matters for a planned exit before the close.
 */
public record MarketSession(ZoneId zone, LocalTime open, LocalTime close) {
    public static final ZoneId NEW_YORK = ZoneId.of("America/New_York");
    public static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    /** NYSE and Nasdaq regular session. */
    public static final MarketSession US_EQUITIES = new MarketSession(NEW_YORK, LocalTime.of(9, 30), LocalTime.of(16, 0));
    /** Xetra regular session. */
    public static final MarketSession XETRA = new MarketSession(BERLIN, LocalTime.of(9, 0), LocalTime.of(17, 30));

    public MarketSession {
        Objects.requireNonNull(zone, "zone");
        Objects.requireNonNull(open, "open");
        Objects.requireNonNull(close, "close");
        if (!open.isBefore(close)) throw new IllegalArgumentException("open must be before close");
    }

    /** The regular session of a market zone; empty for zones whose session is not known here. */
    public static java.util.Optional<MarketSession> of(ZoneId zone) {
        if (NEW_YORK.equals(zone)) return java.util.Optional.of(US_EQUITIES);
        if (BERLIN.equals(zone)) return java.util.Optional.of(XETRA);
        return java.util.Optional.empty();
    }
}
