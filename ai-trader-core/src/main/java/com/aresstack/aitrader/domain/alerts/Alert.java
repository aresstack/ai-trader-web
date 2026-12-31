package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Objects;

/**
 * An alarm: the program watches a condition for the user and tells them when it has come true. Immutable; every
 * change is a new record with the same id.
 *
 * @param instrument   the security, or null for an alarm about no single one (a keyword in the news, any order)
 * @param listing      the venue whose price counts, or null
 * @param note         the user's own words, shown with the notice; may be empty
 * @param by           who set it: empty for the user, otherwise e.g. "Handelsberater" or "Handelsideen"
 * @param key          the name under which whoever set it finds it again, e.g. "event:…"; empty when nobody does
 * @param repeating    goes off every time, not only once
 * @param until        ends by itself then; null for no end
 * @param on           switched on
 * @param proposed     only a proposal so far; it counts once the user has agreed
 * @param created      when it was set or last changed; what happened before does not count
 * @param createdPrice the price at that time, or null while none was known
 * @param memory       what the condition remembers
 * @param watchedUntil up to when the program has watched; what came after is checked when it is back
 * @param last         the last time it went off, or null
 */
public record Alert(String id, Instrument instrument, Listing listing, AlertCondition condition, String note, String by, String key,
                    boolean repeating, Instant until, boolean on, boolean proposed, Instant created, BigDecimal createdPrice,
                    AlertMemory memory, Instant watchedUntil, AlertHit last) {
    /** In front of the key of an alarm that one for a whole list keeps for a security on it. */
    private static final String PART = "list:";

    public Alert {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(created, "created");
        note = note == null ? "" : note.strip();
        by = by == null ? "" : by.strip();
        key = key == null ? "" : key.strip();
        memory = memory == null ? AlertMemory.EMPTY : memory;
        watchedUntil = watchedUntil == null ? created : watchedUntil;
    }

    /** Whom it is about: the security's name, or for a whole list "Jeder in „Meine Werte“"; empty when it is about anything. */
    public String name() {
        return instrument == null ? condition.about() : instrument.name();
    }

    /** Currency its prices are in; empty when unknown. */
    public String currency() {
        return listing != null && !listing.currency().isBlank() ? listing.currency() : instrument == null ? "" : instrument.currency();
    }

    /** What it waits for: "unter 200,00 €". */
    public String text() {
        return condition.text(this);
    }

    /** Name and condition in one line: "Demo Industrie AG unter 200,00 €". */
    public String line() {
        return name().isEmpty() ? text() : name() + " " + text();
    }

    /** What has happened last, behind its name: "Demo Industrie AG unter 200,00 €", "Demo Industrie AG: Gewinnmitnahme prüfen". */
    public String headline() {
        if (last == null) return line();
        return name().isEmpty() ? last.headline() : name() + (last.sentence().startsWith(":") ? ": " : " ") + last.headline();
    }

    /** The alarm as one speaks about it on this day: what it reported on an earlier one was not "heute". */
    public Alert on(LocalDate today, ZoneId zone) {
        return last == null || last.time().atZone(zone).toLocalDate().equals(today) ? this : later();
    }

    /** The same where the time stands beside what it reported last. */
    public Alert later() {
        return last == null ? this : new Alert(id, instrument, listing, condition, note, by, key, repeating, until, on, proposed, created,
                createdPrice, memory, watchedUntil, last.later());
    }

    /** The key under which this alarm for a whole list keeps the one for a security on it. */
    public String part(Instrument security) {
        return PART + id + ":" + security.id();
    }

    /** The id of the alarm for a whole list that keeps this one; empty when it stands for itself. */
    public String partOf() {
        int end = key.startsWith(PART) ? key.indexOf(':', PART.length()) : -1;
        return end < 0 ? "" : key.substring(PART.length(), end);
    }

    /** Set by the user, not by an advisor or a part of the program. */
    public boolean own() {
        return by.isEmpty();
    }

    public boolean expired(Instant now) {
        return until != null && !until.isAfter(now);
    }

    /** Whether it is being watched at that time. */
    public boolean armed(Instant now) {
        return on && !proposed && !expired(now);
    }

    /** Whether it has gone off and the user has not confirmed that yet. */
    public boolean unseen() {
        return last != null && !last.seen();
    }

    public Alert with(AlertMemory newMemory) {
        return newMemory.equals(memory) ? this : new Alert(id, instrument, listing, condition, note, by, key, repeating, until, on, proposed,
                created, createdPrice, newMemory, watchedUntil, last);
    }

    public Alert watched(Instant now) {
        return !now.isAfter(watchedUntil) ? this : new Alert(id, instrument, listing, condition, note, by, key, repeating, until, on, proposed,
                created, createdPrice, memory, now, last);
    }

    /** It has gone off: an alarm for once is done with that. */
    public Alert hit(AlertHit hit, AlertMemory newMemory) {
        return new Alert(id, instrument, listing, condition, note, by, key, repeating, until, repeating && on, proposed, created, createdPrice,
                newMemory, watchedUntil, hit);
    }

    /** One of its list has reported. Its own notice is that one's, so there is nothing to confirm here, and it goes on. */
    public Alert reported(AlertHit hit) {
        return new Alert(id, instrument, listing, condition, note, by, key, repeating, until, on, proposed, created, createdPrice, memory,
                watchedUntil, hit.confirmed());
    }

    public Alert confirmed() {
        return last == null || last.seen() ? this : new Alert(id, instrument, listing, condition, note, by, key, repeating, until, on, proposed,
                created, createdPrice, memory, watchedUntil, last.confirmed());
    }

    public Alert switchedOff() {
        return new Alert(id, instrument, listing, condition, note, by, key, repeating, until, false, proposed, created, createdPrice, memory,
                watchedUntil, last);
    }

    /** Watched anew from now on: nothing of what it remembered counts any more. */
    public Alert armedAt(Instant now, BigDecimal price) {
        return new Alert(id, instrument, listing, condition, note, by, key, repeating, until, true, false, now, price, AlertMemory.EMPTY, now,
                last == null ? null : last.confirmed());
    }

    public Alert with(AlertCondition newCondition) {
        return new Alert(id, instrument, listing, newCondition, note, by, key, repeating, until, on, proposed, created, createdPrice, memory,
                watchedUntil, last);
    }

    public Alert with(String newNote, boolean everyTime, Instant end) {
        return new Alert(id, instrument, listing, condition, newNote, by, key, everyTime, end, on, proposed, created, createdPrice, memory,
                watchedUntil, last);
    }

    public Alert at(Listing newListing) {
        return new Alert(id, instrument, newListing, condition, note, by, key, repeating, until, on, proposed, created, createdPrice, memory,
                watchedUntil, last);
    }

    /** The price it was set at, when that became known only afterwards. */
    public Alert setAt(BigDecimal price) {
        return new Alert(id, instrument, listing, condition, note, by, key, repeating, until, on, proposed, created, price, memory, watchedUntil, last);
    }
}
