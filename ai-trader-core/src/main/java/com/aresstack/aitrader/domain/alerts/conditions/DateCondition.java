package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A date of the security comes near: its figures, the day without the dividend, the expiry of a derivative.
 *
 * @param what which dates count, see {@link Due#what()}; empty for all of them
 * @param days so many days before; 0 on the day itself
 */
public record DateCondition(String what, int days, Dates dates) implements AlertCondition {
    public static final String KIND = "date";
    public static final String EARNINGS = "earnings", DIVIDEND = "dividend", MEETING = "meeting", EXPIRY = "expiry";
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEEE, d. MMMM", Locale.GERMANY);
    private static final DateTimeFormatter WEEKDAY = DateTimeFormatter.ofPattern("EEEE", Locale.GERMANY);
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("d. MMMM", Locale.GERMANY);
    /** So many days back a date is still worth telling to somebody who comes back. */
    private static final int NEWS = 31;

    /** The dates of a security, those to come and those that have passed. Answers at once from what is known. */
    @FunctionalInterface
    public interface Dates {
        List<Due> dates(Instrument instrument);
    }

    /**
     * @param what  one of the names above
     * @param label as the user reads it, e.g. "Quartalszahlen"
     * @param hint  when on that day, e.g. "vor Börsenbeginn"; may be empty
     */
    public record Due(String what, LocalDate date, String label, String hint) {
        public Due {
            Objects.requireNonNull(date, "date");
            hint = hint == null ? "" : hint;
        }
    }

    public DateCondition {
        what = what == null || what.equals("any") ? "" : what;
        Objects.requireNonNull(dates, "dates");
        if (days < 0 || days > 60) throw new IllegalArgumentException("Es gehen 0 bis 60 Tage vorher.");
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("what", what.isEmpty() ? "any" : what);
        settings.put("days", Integer.toString(days));
        return settings;
    }

    @Override public String text(Alert alert) {
        return label(what) + switch (days) {
            case 0 -> " am selben Tag";
            case 1 -> " einen Tag vorher";
            default -> " " + days + " Tage vorher";
        };
    }

    private static String label(String what) {
        return switch (what) {
            case EARNINGS -> "Quartalszahlen";
            case DIVIDEND -> "Dividendentermin";
            case MEETING -> "Hauptversammlung";
            case EXPIRY -> "Verfall";
            default -> "jeder Termin";
        };
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.TIME);
    }

    /** Those of the wanted kind, the next one first; also what has passed. */
    private List<Due> all(Alert alert) {
        return alert.instrument() == null ? List.of() : dates.dates(alert.instrument()).stream().filter(due -> what.isEmpty() || what.equals(due.what()))
                .sorted(Comparator.comparing(Due::date)).toList();
    }

    @Override public String missing(Alert alert) {
        return all(alert).isEmpty() ? "noch kein Termin bekannt" : "";
    }

    /** One that has passed is none to wait for. */
    @Override public String missing(Situation now) {
        return coming(now).isEmpty() ? "noch kein Termin bekannt" : "";
    }

    private List<Due> coming(Situation now) {
        return all(now.alert()).stream().filter(due -> !due.date().isBefore(today(now))).toList();
    }

    /** What passed without a word because nobody watched, or because the date became known too late; the oldest first. */
    private List<Due> passed(Situation now) {
        LocalDate set = day(now.alert().created(), now), month = today(now).minusDays(NEWS), from = set.isAfter(month) ? set : month;
        return all(now.alert()).stream().filter(due -> due.date().isBefore(today(now)) && !due.date().isBefore(from)
                && !now.memory().handled(id(due))).toList();
    }

    private static LocalDate today(Situation now) {
        return day(now.time(), now);
    }

    private static LocalDate day(Instant time, Situation now) {
        return time.atZone(now.zone()).toLocalDate();
    }

    private static String id(Due due) {
        return due.what() + " " + due.date();
    }

    /** "Dienstag, 3. März, vor Börsenbeginn". */
    private static String when(Due due) {
        return DAY.format(due.date()) + (due.hint().isEmpty() ? "" : ", " + due.hint());
    }

    @Override public Optional<Distance> distance(Situation now) {
        LocalDate today = today(now);
        return coming(now).stream().findFirst().map(due -> {
            long left = ChronoUnit.DAYS.between(today, due.date());
            return new Distance(Math.max(0, left - days), left == 0 ? "heute" : left == 1 ? "morgen" : "in " + left + " Tagen");
        });
    }

    @Override public Finding check(Situation now) {
        AlertMemory memory = now.memory();
        List<Due> passed = passed(now);
        if (!passed.isEmpty()) return Finding.hit(late(passed, now), memory.handledNow(passed.stream().map(DateCondition::id).toList()));
        for (Due due : coming(now)) {
            long left = ChronoUnit.DAYS.between(today(now), due.date());
            if (left > days || memory.handled(id(due))) continue;
            String when = left == 0 ? "heute" : left == 1 ? "morgen" : "in " + left + " Tagen";
            return Finding.hit(new Finding.Hit(now.price().map(spot -> spot.price()).orElse(null), when + " " + due.label(),
                    ": " + when + " " + due.label() + (due.hint().isEmpty() ? "" : ", " + due.hint()), when(due)), memory.handledNow(List.of(id(due))));
        }
        return Finding.nothing(memory);
    }

    /** Told late; its time is the beginning of that day, so that nobody takes it for something of today. */
    private static Finding.Hit late(List<Due> passed, Situation now) {
        Due newest = passed.getLast();
        LocalDate day = newest.date();
        long ago = ChronoUnit.DAYS.between(day, today(now));
        String when = ago == 1 ? "gestern" : "am " + (ago < 7 ? WEEKDAY : DATE).format(day);
        String detail = passed.size() == 1 ? when(newest) : passed.reversed().stream().map(due -> due.label() + ": " + when(due)).collect(Collectors.joining("\n"));
        Instant time = day.atStartOfDay(now.zone()).toInstant(), set = now.alert().created();
        return new Finding.Hit(null, passed.reversed().stream().map(Due::label).distinct().collect(Collectors.joining(", ")),
                ": " + when + " " + newest.label(), detail, time.isBefore(set) ? set : time);
    }

    /** "Termin" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private final Dates dates;

        public Kind(Dates dates) {
            this.dates = dates;
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Termin steht bevor";
        }

        @Override public String group() {
            return NEWS;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.choice("what", "", EARNINGS, AlertField.option(EARNINGS, "Quartalszahlen"),
                            AlertField.option(DIVIDEND, "Dividendentermin"), AlertField.option(MEETING, "Hauptversammlung"),
                            AlertField.option(EXPIRY, "Verfall"), AlertField.option("any", "jeder Termin")),
                    AlertField.number("days", "", "1", "Tage vorher"));
        }

        @Override public Optional<String> unavailable(Instrument instrument) {
            return instrument.isIndex() ? Optional.of("ein Index hat keine Termine") : Optional.empty();
        }

        @Override public boolean repeats() {
            return true;
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            int days;
            try {
                days = AlertText.read(settings.getOrDefault("days", "1"), "Die Zahl der Tage").intValueExact();
            } catch (ArithmeticException fraction) {
                throw new IllegalArgumentException("Die Zahl der Tage muss eine ganze Zahl sein.");
            }
            return new DateCondition(settings.getOrDefault("what", EARNINGS), days, dates);
        }
    }
}
