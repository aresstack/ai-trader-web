package com.aresstack.aitrader.domain.briefing.daily;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * One documented statement a report is made of. The program wrote it from its own data, so every number, day
 * and name in it is right; whoever words the report may use these statements and nothing else.
 *
 * @param id        short name inside its report, e.g. "M3"
 * @param section   the part of the report it belongs to
 * @param subject   whom it is about as a list shows it, e.g. "DAX"; empty when it is about nobody in particular
 * @param names     every way to call the subject in a sentence, the subject itself among them
 * @param statement the statement as a whole German sentence
 * @param level     the price or value for a table, e.g. "24.318"; empty for none
 * @param change    the move in percent it speaks of; null for none
 * @param day       the day of a date that is still to come or just passed; null when it is no date
 * @param time      its time of day in Germany; null when none is documented
 * @param source    who documented it, e.g. "comdirect"
 * @param at        the moment the data are from; null when unknown
 * @param url       address at the publisher; empty for none
 * @param place     where the program shows more; null for nowhere
 * @param weight    how much it matters inside its part, the heaviest first
 * @param secret    true for the user's own amounts: the report shows them, a language model never gets them
 */
public record DailyFact(String id, DailySection section, String subject, List<String> names, String statement, String level,
                        Double change, LocalDate day, LocalTime time, String source, Instant at, String url, DailyPlace place,
                        int weight, boolean secret) {
    public DailyFact {
        Objects.requireNonNull(section, "section");
        id = text(id);
        subject = text(subject);
        statement = text(statement);
        if (statement.isEmpty()) throw new IllegalArgumentException("Ein Baustein braucht einen Satz.");
        Set<String> all = new LinkedHashSet<>();
        if (!subject.isEmpty()) all.add(subject);
        if (names != null) names.stream().map(DailyFact::text).filter(name -> !name.isEmpty()).forEach(all::add);
        names = List.copyOf(all);
        level = text(level);
        source = text(source);
        url = text(url);
        if (day == null) time = null;
    }

    /** A statement about somebody; the rest is added with the {@code with…} methods. */
    public static DailyFact of(DailySection section, String subject, String statement, int weight) {
        return new DailyFact("", section, subject, List.of(), statement, "", null, null, null, "", null, "", null, weight, false);
    }

    /** A statement about nobody in particular. */
    public static DailyFact of(DailySection section, String statement, int weight) {
        return of(section, "", statement, weight);
    }

    public DailyFact withId(String newId) {
        return new DailyFact(newId, section, subject, names, statement, level, change, day, time, source, at, url, place, weight, secret);
    }

    public DailyFact named(List<String> further) {
        return new DailyFact(id, section, subject, further, statement, level, change, day, time, source, at, url, place, weight, secret);
    }

    public DailyFact withFigures(String newLevel, Double newChange) {
        return new DailyFact(id, section, subject, names, statement, newLevel, newChange, day, time, source, at, url, place, weight, secret);
    }

    public DailyFact on(LocalDate newDay, LocalTime newTime) {
        return new DailyFact(id, section, subject, names, statement, level, change, newDay, newTime, source, at, url, place, weight, secret);
    }

    public DailyFact from(String newSource, Instant newAt, String newUrl) {
        return new DailyFact(id, section, subject, names, statement, level, change, day, time, newSource, newAt, newUrl, place, weight, secret);
    }

    public DailyFact shownIn(DailyPlace newPlace) {
        return new DailyFact(id, section, subject, names, statement, level, change, day, time, source, at, url, newPlace, weight, secret);
    }

    /** The same statement kept away from any language model. */
    public DailyFact kept() {
        return new DailyFact(id, section, subject, names, statement, level, change, day, time, source, at, url, place, weight, true);
    }

    private static String text(String text) {
        return text == null ? "" : text.strip();
    }
}
