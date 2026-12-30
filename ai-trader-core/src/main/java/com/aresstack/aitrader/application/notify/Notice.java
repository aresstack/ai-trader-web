package com.aresstack.aitrader.application.notify;

import com.aresstack.aitrader.domain.Instrument;

import java.time.Instant;
import java.util.Objects;

/**
 * Something the user should learn about now, wherever they are working in the program: an alarm went off, a
 * practice order was filled, a report is ready, a data source stopped answering.
 *
 * @param id         names the occasion; a later notice with the same id replaces the earlier one
 * @param kind       what sort of thing happened; decides sound and place of the notice
 * @param title      one short line, e.g. "Demo Industrie AG über 50,00"
 * @param text       what else there is to say, may be empty
 * @param instrument the security it is about, or null
 * @param time       when it happened
 * @param open       brings the place on screen the notice is about, or null when there is none
 */
public record Notice(String id, Kind kind, String title, String text, Instrument instrument, Instant time, Runnable open) {
    public enum Kind {
        /** A condition the user set has come true. */
        ALARM,
        /** An order was filled, changed or cancelled. */
        ORDER,
        /** A headline or a date the user asked to be told about. */
        NEWS,
        /** Something prepared for the user is ready, e.g. an advisor's report. */
        REPORT,
        /** Something does not work and the user can do something about it. */
        PROBLEM,
        /** Good to know, nothing to do. */
        INFO
    }

    public Notice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(time, "time");
        title = title == null ? "" : title.strip();
        text = text == null ? "" : text.strip();
        if (title.isEmpty()) throw new IllegalArgumentException("Eine Meldung braucht eine Überschrift.");
    }

    public Notice(String id, Kind kind, String title, String text, Instant time) {
        this(id, kind, title, text, null, time, null);
    }
}
