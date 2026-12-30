package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;

import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * One thing the calendar shows: a company's report, a dividend, an economic release with all its figures, a
 * central bank meeting, an expiry day, the end of an own warrant. What the sources list as many rows is one item here.
 *
 * @param id      identifier of the first entry; stays the same while the program runs, also when the date moves
 * @param moment  when it happens in German time
 * @param title   short name, e.g. "NVIDIA" or "US-Inflation"
 * @param size    how much room it deserves
 * @param score   finer order inside a size; higher counts more
 * @param own     the own value it concerns; null when none
 * @param entries the calendar's entries behind it, the telling one first
 * @param topic   what the economic date means; null for companies and for titles nobody knows
 * @param country country of an economic date in German; empty for companies
 */
public record CalendarItem(String id, Group group, GermanMoment moment, String title, Size size, double score, OwnValue own,
                           List<CalendarEntry> entries, EconomicTopics.Topic topic, String country) {
    /** What kind of date it is, as the user tells them apart. */
    public enum Group {
        REPORT("Quartalszahlen"), EX_DIVIDEND("Ex-Tag"), DIVIDEND_PAYMENT("Dividende wird gezahlt"), MEETING("Hauptversammlung"),
        SPLIT("Aktiensplit"), CAPITAL("Kapitalmaßnahme"), LISTING("Börsengang"),
        /** A warrant, knock-out or certificate of the user ends, see {@link ProductEnd}. */
        PRODUCT_END("Letzter Tag"),
        CENTRAL_BANK("Notenbank"), ECONOMY("Konjunktur"), POLITICS("Politik"), EXPIRY("Verfallstag"), HOLIDAY("Feiertag");

        private final String label;

        Group(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Whether it is about a company; a chart, a portrait and former reports belong to it. */
        public boolean company() {
            return switch (this) {
                case REPORT, EX_DIVIDEND, DIVIDEND_PAYMENT, MEETING, SPLIT, CAPITAL, LISTING -> true;
                default -> false;
            };
        }

        /** Whether it is about one security, which is named with it, and not about a country or an exchange. */
        public boolean security() {
            return company() || this == PRODUCT_END;
        }
    }

    public enum Size {
        LARGE, MEDIUM, SMALL
    }

    public CalendarItem {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(moment, "moment");
        Objects.requireNonNull(size, "size");
        title = title == null ? "" : title;
        country = country == null ? "" : country;
        entries = List.copyOf(entries);
        if (entries.isEmpty()) throw new IllegalArgumentException("an item needs an entry");
    }

    /** The entry that tells most: the report itself, the key figure of a release. */
    public CalendarEntry entry() {
        return entries.get(0);
    }

    public LocalDate day() {
        return moment.day();
    }

    public boolean mine() {
        return own != null;
    }

    /** Names the date over restarts and also after it moved, for files, reminders and whatever else is kept about it. */
    public String key() {
        EventSubject subject = entry().subject();
        LocalDate first = entry().firstKnown().dated() ? entry().firstKnown().date() : day();
        // Two decisions of one government may fall on the same day, two releases of one figure do not.
        boolean byTitle = topic == null || group == Group.POLITICS;
        String who = subject.company() || subject.named() ? subject.display() : country + "-" + (byTitle ? title : topic.id());
        return (group.name() + "-" + who + "-" + first).toLowerCase(Locale.ROOT).replaceAll("[^\\p{Alnum}-]+", "-");
    }

    /** The day is derived from earlier years; no source knows it announced. */
    public boolean estimated() {
        return entries.stream().filter(entry -> day(entry).filter(day()::equals).isPresent()).allMatch(entry -> entry.status() == EventStatus.ESTIMATED);
    }

    /** The day had been announced and is another one now. A guess that came out differently does not count. */
    public boolean moved() {
        return entries.stream().anyMatch(CalendarEntry::rescheduled);
    }

    /** The sources name different days or parts of the day. */
    public boolean conflicting() {
        return entries.stream().anyMatch(CalendarEntry::conflicting) || differentDays();
    }

    /** The sources name different days of one report. Who only guesses the day has no say once somebody knows it. */
    boolean differentDays() {
        boolean guess = estimated();
        return entries.stream().filter(entry -> guess || entry.status() != EventStatus.ESTIMATED).map(CalendarItem::day).distinct().count() > 1;
    }

    private static Optional<LocalDate> day(CalendarEntry entry) {
        return GermanMoment.of(entry.timing()).map(GermanMoment::day);
    }
}
