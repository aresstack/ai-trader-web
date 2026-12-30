package com.aresstack.aitrader.application.tools;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * The arguments of one call, read the way models write them: a number as text, a day in words, several names in one
 * text. What cannot be read is explained in the words the model gets back.
 */
public final class ToolArguments {
    /** How a parameter that takes a day is described to a model. */
    public static final String DAY = "Day as YYYY-MM-DD or DD.MM.YYYY, or heute, gestern, morgen, a weekday.";
    private static final DateTimeFormatter GERMAN = DateTimeFormatter.ofPattern("d.M.uuuu");

    private final Map<String, Object> values;

    private ToolArguments(Map<String, Object> values) {
        this.values = values;
    }

    public static ToolArguments of(Map<String, Object> values) {
        return new ToolArguments(values == null ? Map.of() : values);
    }

    /** Whether something was given; a null or an empty text is nothing. */
    public boolean has(String name) {
        return !text(name).isEmpty();
    }

    /** Empty when the argument is missing. */
    public String text(String name) {
        Object value = values.get(name);
        return value == null ? "" : value.toString().strip();
    }

    /** Several entries in one text, separated by commas, semicolons or line breaks, or a list; each one once. */
    public List<String> several(String name) {
        List<String> entries = new ArrayList<>();
        Collection<?> given = values.get(name) instanceof Collection<?> list ? list : List.of(text(name).split("[;,\\n]"));
        for (Object entry : given) {
            String one = entry == null ? "" : entry.toString().strip();
            if (!one.isEmpty() && !entries.contains(one)) entries.add(one);
        }
        return entries;
    }

    /**
     * The entries of a list, each read like the arguments of a call; empty when none was given.
     *
     * @throws IllegalArgumentException when something else stands there
     */
    public List<ToolArguments> entries(String name) {
        if (!has(name)) return List.of();
        List<ToolArguments> entries = new ArrayList<>();
        for (Object entry : values.get(name) instanceof Collection<?> list ? list : List.of(values.get(name))) {
            if (!(entry instanceof Map<?, ?> fields)) throw new IllegalArgumentException(name + " ist eine Liste, und jeder Eintrag nennt seine Felder beim Namen.");
            Map<String, Object> read = new LinkedHashMap<>();
            fields.forEach((field, value) -> read.put(String.valueOf(field), value));
            entries.add(new ToolArguments(read));
        }
        return entries;
    }

    public boolean flag(String name) {
        return switch (text(name).toLowerCase(Locale.ROOT)) {
            case "true", "yes", "ja", "an", "1" -> true;
            default -> false;
        };
    }

    /** A whole number between 1 and {@code most}; the fallback when none is given or it cannot be read. */
    public int whole(String name, int fallback, int most) {
        try {
            return number(name).map(value -> Math.max(1, Math.min(most, value.intValue()))).orElse(fallback);
        } catch (IllegalArgumentException unreadable) {
            return fallback;
        }
    }

    /**
     * A number, also written in German: "1.234,5" and "12,50 €".
     *
     * @throws IllegalArgumentException when something else stands there
     */
    public Optional<BigDecimal> number(String name) {
        if (values.get(name) instanceof Number value) return Optional.of(new BigDecimal(value.toString()));
        String given = text(name);
        if (given.isEmpty()) return Optional.empty();
        String digits = given.replaceAll("[\\s\\u00a0\\u202f€$%]|(?i)(euro?|usd|dollar|prozent|stück)", "").replace('−', '-');
        if (digits.lastIndexOf(',') > digits.lastIndexOf('.')) digits = digits.replace(".", "").replace(',', '.');
        else digits = digits.replace(",", "");
        try {
            return Optional.of(new BigDecimal(digits));
        } catch (NumberFormatException unreadable) {
            throw new IllegalArgumentException("„" + given + "“ bei " + name + " ist keine Zahl.");
        }
    }

    /** @throws IllegalArgumentException when the words name no day */
    public Optional<LocalDate> day(String name, LocalDate today) {
        String words = text(name).toLowerCase(Locale.ROOT);
        if (words.isEmpty()) return Optional.empty();
        switch (words) {
            case "heute", "today", "jetzt", "now" -> { return Optional.of(today); }
            case "gestern", "yesterday" -> { return Optional.of(today.minusDays(1)); }
            case "vorgestern" -> { return Optional.of(today.minusDays(2)); }
            case "morgen", "tomorrow" -> { return Optional.of(today.plusDays(1)); }
            case "übermorgen" -> { return Optional.of(today.plusDays(2)); }
            default -> { }
        }
        for (DayOfWeek day : DayOfWeek.values()) {
            // The next one, because a weekday is said about what is ahead; today when it is today.
            if (words.equals(day.getDisplayName(TextStyle.FULL, Locale.GERMAN).toLowerCase(Locale.ROOT)) || words.equals(day.name().toLowerCase(Locale.ROOT))) {
                return Optional.of(today.with(TemporalAdjusters.nextOrSame(day)));
            }
        }
        try {
            if (words.matches("\\d{4}-\\d\\d?-\\d\\d?.*")) return Optional.of(LocalDate.parse(words.substring(0, 10)));
            // "29.12." is a day of the running year.
            return Optional.of(LocalDate.parse(words.matches("\\d\\d?\\.\\d\\d?\\.?") ? words.replaceAll("\\.$", "") + "." + today.getYear() : words, GERMAN));
        } catch (DateTimeException | StringIndexOutOfBoundsException unreadable) {
            throw new IllegalArgumentException("Den Tag „" + text(name) + "“ verstehe ich nicht. Schreib JJJJ-MM-TT, TT.MM.JJJJ, heute, gestern, morgen oder einen Wochentag.");
        }
    }
}
