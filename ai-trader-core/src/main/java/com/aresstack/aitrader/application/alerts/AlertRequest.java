package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.conditions.PriceCondition;
import com.aresstack.aitrader.domain.alerts.conditions.TimeCondition;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * An alarm somebody wants. {@code AlertRequest.above(instrument, listing, price).atClose().note("…")} is the
 * usual way to write one, {@code AlertRequest.at(time).title("…")} a reminder.
 *
 * @param instrument the security, or null for an alarm about no single one
 * @param listing    the venue whose price counts; null takes the one the program would open
 * @param note       one sentence that is shown with the notice; may be empty
 * @param by         who asks for it; empty for the user
 * @param key        a name under which the asker finds it again; an alarm with the same key is replaced
 * @param everyTime  goes off every time, not only once
 * @param until      ends by itself then; null for no end
 */
public record AlertRequest(Instrument instrument, Listing listing, AlertCondition condition, String note, String by, String key,
                           boolean everyTime, Instant until) {
    public AlertRequest {
        Objects.requireNonNull(condition, "condition");
        note = note == null ? "" : note.strip();
        by = by == null ? "" : by.strip();
        key = key == null ? "" : key.strip();
    }

    public static AlertRequest of(Instrument instrument, Listing listing, AlertCondition condition) {
        return new AlertRequest(instrument, listing, condition, "", "", "", false, null);
    }

    /** Goes off when the price rises to it or beyond. */
    public static AlertRequest above(Instrument instrument, Listing listing, BigDecimal price) {
        return of(instrument, listing, PriceCondition.above(price));
    }

    /** Goes off when the price falls to it or beyond. */
    public static AlertRequest below(Instrument instrument, Listing listing, BigDecimal price) {
        return of(instrument, listing, PriceCondition.below(price));
    }

    /** A reminder: goes off at that time. It is about no security until {@link #about} names one. */
    public static AlertRequest at(Instant when) {
        return of(null, null, new TimeCondition(when, ""));
    }

    /** What a reminder says; for reminders only. */
    public AlertRequest title(String text) {
        return condition instanceof TimeCondition time ? with(new TimeCondition(time.when(), text)) : this;
    }

    /** Counts only the price the day closes at; for alarms on a price only. */
    public AlertRequest atClose() {
        return condition instanceof PriceCondition price ? with(price.closing()) : this;
    }

    public AlertRequest about(Instrument security, Listing venue) {
        return new AlertRequest(security, venue, condition, note, by, key, everyTime, until);
    }

    public AlertRequest note(String text) {
        return new AlertRequest(instrument, listing, condition, text, by, key, everyTime, until);
    }

    public AlertRequest by(String who) {
        return new AlertRequest(instrument, listing, condition, note, who, key, everyTime, until);
    }

    public AlertRequest key(String name) {
        return new AlertRequest(instrument, listing, condition, note, by, name, everyTime, until);
    }

    public AlertRequest repeating() {
        return repeating(true);
    }

    public AlertRequest repeating(boolean always) {
        return new AlertRequest(instrument, listing, condition, note, by, key, always, until);
    }

    public AlertRequest until(Instant end) {
        return new AlertRequest(instrument, listing, condition, note, by, key, everyTime, end);
    }

    private AlertRequest with(AlertCondition other) {
        return new AlertRequest(instrument, listing, other, note, by, key, everyTime, until);
    }
}
