package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.Instrument;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Something that happened once and that an alarm may wait for: a headline, a reported insider purchase, a new
 * rating, an execution of an order.
 *
 * @param source  who reports it: one of the names below, or a feature's own
 * @param id      the same thing keeps its id however often it is reported
 * @param time    when it happened; null when the source names only a day (see {@link #DAY}) or nothing, then what is
 *                there at the first look counts as old
 * @param title   in the user's words, e.g. the headline
 * @param text    what else there is to say, may be empty
 * @param about   everything the security is known by: instrument ids, ISIN, WKN, symbols; empty for general news
 * @param details further facts a condition looks at, by name
 */
public record Happening(String source, String id, Instant time, String title, String text, Set<String> about,
                        Map<String, String> details) {
    public static final String NEWS = "news", INSIDER = "insider", ANALYSTS = "analysts", ORDERS = "orders", SCREENER = "screener";
    /** Name of the detail that holds the day, as 2026-12-30, where no time is known. */
    public static final String DAY = "day";
    /** Name of the detail that holds every other id it was ever reported under, with blanks between them. */
    public static final String ALSO = "also";

    public Happening {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(id, "id");
        title = title == null ? "" : title.strip();
        text = text == null ? "" : text.strip();
        about = keys(about);
        details = details == null ? Map.of() : Map.copyOf(details);
    }

    public Happening(String source, String id, Instant time, String title, String text, Set<String> about) {
        this(source, id, time, title, text, about, Map.of());
    }

    /** Whether it is about this security, by any of its names. */
    public boolean about(Instrument instrument) {
        if (instrument == null || about.isEmpty()) return false;
        for (String key : keysOf(instrument)) if (about.contains(key)) return true;
        return false;
    }

    public String detail(String name) {
        return details.getOrDefault(name, "");
    }

    /** Every id it may have been told under before, its own among them. */
    public Set<String> ids() {
        Set<String> ids = new TreeSet<>(List.of(detail(ALSO).split(" ")));
        ids.remove("");
        ids.add(id);
        return ids;
    }

    /** The day it is dated by; empty when the source names none or knows the very time. */
    public Optional<LocalDate> day() {
        return Optional.ofNullable(details.get(DAY)).map(LocalDate::parse);
    }

    /** What a security can be recognised by. A symbol alone is left out: the same letters mean other companies elsewhere. */
    public static Set<String> keysOf(Instrument instrument) {
        return keys(List.of(instrument.id(), instrument.isin(), instrument.wkn()));
    }

    private static Set<String> keys(Collection<String> values) {
        Set<String> keys = new TreeSet<>();
        if (values != null) {
            for (String value : values) if (value != null && !value.isBlank()) keys.add(value.strip().toUpperCase(Locale.ROOT));
        }
        return keys;
    }
}
