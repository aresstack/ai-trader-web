package com.aresstack.aitrader.domain.briefing.daily;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Locale;
import java.util.Optional;

/** The four reports the advisors prepare, each for its own moment of the trading week. */
public enum DailyKind {
    /** What happened over night and what the day brings. */
    MORNING("morgen", "Morgenbericht", "Morgen", LocalTime.of(7, 30)),
    /** Half an hour before Wall Street opens: the day so far and what may move the American shares. */
    BEFORE_NEW_YORK("new-york", "Vor New York", "Vor New York", LocalTime.of(15, 0)),
    /** After the close in New York: how the day went, and what became of the morning. */
    EVENING("abend", "Abendbericht", "Abend", LocalTime.of(22, 15)),
    /** On Saturday: the week behind and the week ahead. */
    WEEK("woche", "Wochenbericht", "Woche", LocalTime.of(10, 0));

    private final String id;
    private final String title;
    private final String label;
    private final LocalTime usual;

    DailyKind(String id, String title, String label, LocalTime usual) {
        this.id = id;
        this.title = title;
        this.label = label;
        this.usual = usual;
    }

    /** Stable name for files and tools. */
    public String id() {
        return id;
    }

    /** What stands above the report, e.g. "Morgenbericht". */
    public String title() {
        return title;
    }

    /** The report as a sentence names it, e.g. "Bericht vor New York"; above the report its {@link #title} says enough. */
    public String noun() {
        return this == BEFORE_NEW_YORK ? "Bericht vor New York" : title;
    }

    /** The short name for a list or a choice, e.g. "Morgen". */
    public String label() {
        return label;
    }

    /** When the report is written as long as the user has not chosen another time, German time. */
    public LocalTime usual() {
        return usual;
    }

    /** From when on it is the report that fits its day; earlier it would have nothing new to say. German time. */
    public LocalTime from() {
        return switch (this) {
            case MORNING, WEEK -> LocalTime.MIDNIGHT;
            case BEFORE_NEW_YORK -> LocalTime.of(12, 0);
            case EVENING -> LocalTime.of(17, 30);
        };
    }

    /** The report that fits a moment: what somebody wants who just asks for "the report". */
    public static DailyKind at(LocalDate day, LocalTime time) {
        if (day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY) return WEEK;
        if (time.isBefore(BEFORE_NEW_YORK.from())) return MORNING;
        return time.isBefore(EVENING.from()) ? BEFORE_NEW_YORK : EVENING;
    }

    /** The report somebody means, by its name or a word for it; empty when the word names none. */
    public static Optional<DailyKind> of(String text) {
        String word = text == null ? "" : text.strip().toLowerCase(Locale.GERMAN).replace('_', '-');
        if (word.isEmpty()) return Optional.empty();
        for (DailyKind kind : values()) {
            if (word.equals(kind.id) || word.equals(kind.label.toLowerCase(Locale.GERMAN)) || word.equals(kind.title.toLowerCase(Locale.GERMAN))
                    || word.equals(kind.name().toLowerCase(Locale.ROOT).replace('_', '-'))) return Optional.of(kind);
        }
        if (word.contains("morg") || word.contains("früh")) return Optional.of(MORNING);
        if (word.contains("york") || word.contains("nachmittag") || word.contains("vorbörs") || word.contains("eröffnung")) return Optional.of(BEFORE_NEW_YORK);
        if (word.contains("abend") || word.contains("tagesbilanz") || word.contains("handelsschluss")) return Optional.of(EVENING);
        if (word.contains("woche")) return Optional.of(WEEK);
        return Optional.empty();
    }
}
