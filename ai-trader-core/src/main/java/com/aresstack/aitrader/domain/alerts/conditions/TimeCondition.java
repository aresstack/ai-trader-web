package com.aresstack.aitrader.domain.alerts.conditions;

import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertField;
import com.aresstack.aitrader.domain.alerts.AlertKind;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.AlertText;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Situation;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A reminder: a time has come. It has nothing to do with a price and needs no security.
 *
 * @param title what is to be remembered, as a whole sentence or a few words; may be empty
 */
public record TimeCondition(Instant when, String title) implements AlertCondition {
    public static final String KIND = "time";
    private static final ZoneId BERLIN = ZoneId.of("Europe/Berlin");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM, HH:mm", Locale.GERMANY);

    public TimeCondition {
        Objects.requireNonNull(when, "when");
        title = title == null ? "" : title.strip();
    }

    @Override public String kind() {
        return KIND;
    }

    @Override public Map<String, String> settings() {
        Map<String, String> settings = new LinkedHashMap<>();
        settings.put("when", when.toString());
        settings.put("title", title);
        return settings;
    }

    @Override public String text(Alert alert) {
        ZonedDateTime local = when.atZone(BERLIN);
        String time = (local.toLocalDate().equals(alert.created().atZone(BERLIN).toLocalDate()) ? TIME : DAY).format(local) + " Uhr";
        return title.isEmpty() ? "Erinnerung um " + time : time + ": " + title;
    }

    @Override public Set<AlertNeed> needs() {
        return Set.of(AlertNeed.TIME);
    }

    @Override public Optional<Distance> distance(Situation now) {
        Duration left = Duration.between(now.time(), when);
        if (left.isNegative()) return Optional.empty();
        long days = ChronoUnit.DAYS.between(now.time().atZone(BERLIN).toLocalDate(), when.atZone(BERLIN).toLocalDate());
        String text = left.compareTo(Duration.ofHours(1)) < 0 ? "in " + Math.max(1, left.toMinutes()) + " Min."
                : days == 0 ? "heute, " + TIME.format(when.atZone(BERLIN)) : days == 1 ? "morgen, " + TIME.format(when.atZone(BERLIN)) : "in " + days + " Tagen";
        return Optional.of(new Distance(left.toMinutes() / 1440d, text));
    }

    @Override public Finding check(Situation now) {
        if (now.time().isBefore(when) || now.memory().get("done").isPresent()) return Finding.nothing(now.memory());
        String text = title.isEmpty() ? "Erinnerung" : title;
        return Finding.hit(new Finding.Hit(null, text, now.alert().instrument() == null ? text : ": " + text, "", when),
                now.memory().with("done", "1"));
    }

    /** "Uhrzeit" in the list of kinds. */
    public static final class Kind implements AlertKind {
        private static final Pattern CLOCK = Pattern.compile("(?:^|\\s)(\\d{1,2})[:.](\\d{2})(?:\\s*Uhr)?$");
        private static final Pattern ISO = Pattern.compile("^\\d{4}-\\d{2}-\\d{2}[T ]\\d{2}:\\d{2}");
        private static final Pattern LATER = Pattern.compile("^in (\\d{1,3}) (min|std|stunde|tag)", Pattern.CASE_INSENSITIVE);
        private static final Pattern DATE = Pattern.compile("^(\\d{1,2})\\.(\\d{1,2})\\.(\\d{2,4})?");
        private final Clock clock;

        /** @param clock tells which day a bare time belongs to */
        public Kind(Clock clock) {
            this.clock = clock;
        }

        @Override public String id() {
            return KIND;
        }

        @Override public String label() {
            return "Uhrzeit";
        }

        @Override public String group() {
            return NEWS;
        }

        /** The clock is the same for all of them. */
        @Override public boolean takesList() {
            return false;
        }

        @Override public List<AlertField> fields() {
            return List.of(AlertField.time("when", "Wann, z. B. 14:30"), AlertField.text("title", "Woran", ""));
        }

        @Override public boolean needsInstrument() {
            return false;
        }

        @Override public boolean takesNote() {
            return false;
        }

        @Override public AlertCondition read(Map<String, String> settings) {
            return new TimeCondition(time(settings.getOrDefault("when", "")), settings.get("title"));
        }

        /**
         * "14:30" is the next time the clock shows that; "morgen 9:00", "24.1. 14:30", "24.1.2027" and "in 20 Minuten"
         * are meant as they stand.
         */
        private Instant time(String text) {
            String said = text.strip();
            try {
                if (ISO.matcher(said).find()) {
                    return said.endsWith("Z") ? Instant.parse(said) : LocalDateTime.parse(said.replace(' ', 'T')).atZone(BERLIN).toInstant();
                }
                return read(said);
            } catch (DateTimeException impossible) {
                throw new IllegalArgumentException("Diese Uhrzeit gibt es nicht: " + said);
            }
        }

        private Instant read(String said) {
            Matcher later = LATER.matcher(said);
            if (later.find()) {
                long count = Long.parseLong(later.group(1));
                String unit = later.group(2).toLowerCase(Locale.ROOT);
                return clock.instant().plus(unit.startsWith("t") ? Duration.ofDays(count) : unit.startsWith("s") ? Duration.ofHours(count) : Duration.ofMinutes(count));
            }
            Matcher clockTime = CLOCK.matcher(said), date = DATE.matcher(said);
            boolean hasDate = date.find();
            boolean hasTime = clockTime.find(hasDate ? Math.min(date.end(), said.length()) : 0);
            boolean tomorrow = said.toLowerCase(Locale.ROOT).startsWith("morgen");
            if (!hasDate && !hasTime && !tomorrow) {
                throw new IllegalArgumentException("Bitte eine Uhrzeit angeben, z. B. 14:30, morgen 9:00 oder in 20 Minuten.");
            }
            ZonedDateTime now = clock.instant().atZone(BERLIN);
            LocalTime time = hasTime ? LocalTime.of(Integer.parseInt(clockTime.group(1)), Integer.parseInt(clockTime.group(2))) : LocalTime.of(9, 0);
            if (tomorrow) return now.toLocalDate().plusDays(1).atTime(time).atZone(BERLIN).toInstant();
            if (!hasDate) {
                ZonedDateTime today = now.toLocalDate().atTime(time).atZone(BERLIN);
                return (today.isAfter(now) ? today : now.toLocalDate().plusDays(1).atTime(time).atZone(BERLIN)).toInstant();
            }
            int day = Integer.parseInt(date.group(1)), month = Integer.parseInt(date.group(2));
            String year = date.group(3);
            LocalDate wanted = LocalDate.of(year == null ? now.getYear() : Integer.parseInt(year) + (year.length() == 2 ? 2000 : 0), month, day);
            if (year == null && wanted.isBefore(now.toLocalDate())) wanted = wanted.plusYears(1);
            return wanted.atTime(time).atZone(BERLIN).toInstant();
        }
    }
}
