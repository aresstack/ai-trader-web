package com.aresstack.aitrader.domain;

import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * Time window of a Time-&amp;-Sales view, as offered by the broker's web widget. Minute windows
 * start at the beginning of a local minute, day windows at local midnight; the server decides how
 * far its history actually reaches.
 */
public enum TimeAndSalesWindow {
    TEN_MINUTES("10 Minuten"),
    SIXTY_MINUTES("60 Minuten"),
    TODAY("Seit heute"),
    SINCE_YESTERDAY("Seit gestern");

    private final String label;

    TimeAndSalesWindow(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Whether it is about the last minutes and so moves on with the clock. */
    public boolean minutes() {
        return this == TEN_MINUTES || this == SIXTY_MINUTES;
    }

    /** First instant of the window relative to a local "now". */
    public Instant start(ZonedDateTime now) {
        Objects.requireNonNull(now, "now");
        ZonedDateTime minute = now.truncatedTo(ChronoUnit.MINUTES);
        ZonedDateTime midnight = now.toLocalDate().atStartOfDay(now.getZone());
        return switch (this) {
            case TEN_MINUTES -> minute.minusMinutes(10).toInstant();
            case SIXTY_MINUTES -> minute.minusMinutes(60).toInstant();
            case TODAY -> midnight.toInstant();
            case SINCE_YESTERDAY -> midnight.minusDays(1).toInstant();
        };
    }
}
