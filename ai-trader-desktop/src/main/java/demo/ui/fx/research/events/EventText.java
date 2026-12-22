package demo.ui.fx.research.events;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** Wording of calendar cells. Shows what is documented and says "unbekannt" for the rest; never fills a gap. */
final class EventText {
    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EE dd.MM.yyyy", Locale.GERMAN);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm");
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");
    private static final List<DateTimeFormatter> MOMENTS = List.of(DateTimeFormatter.ofPattern("d.M.uuuu H:mm"),
            DateTimeFormatter.ofPattern("d.M.uuuu, H:mm"), DateTimeFormatter.ofPattern("uuuu-MM-dd H:mm"), DateTimeFormatter.ofPattern("uuuu-MM-dd'T'H:mm"));
    private static final List<DateTimeFormatter> DAYS = List.of(DateTimeFormatter.ofPattern("d.M.uuuu"), DateTimeFormatter.ISO_LOCAL_DATE);

    private EventText() {
    }

    /** A typed day with or without a time. Without a time it stands for the whole day. */
    record Moment(LocalDate day, LocalTime time) {
        Instant start(ZoneId zone) {
            return (time == null ? day.atStartOfDay() : LocalDateTime.of(day, time)).atZone(zone).toInstant();
        }

        Instant end(ZoneId zone) {
            return (time == null ? day.plusDays(1).atStartOfDay() : LocalDateTime.of(day, time)).atZone(zone).toInstant();
        }
    }

    static Optional<Moment> moment(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        String value = text.strip().replaceAll("\\s+", " ");
        for (DateTimeFormatter format : MOMENTS) {
            try {
                LocalDateTime parsed = LocalDateTime.parse(value, format);
                return Optional.of(new Moment(parsed.toLocalDate(), parsed.toLocalTime()));
            } catch (DateTimeParseException ignored) {
                // Try the next format.
            }
        }
        for (DateTimeFormatter format : DAYS) {
            try {
                return Optional.of(new Moment(LocalDate.parse(value, format), null));
            } catch (DateTimeParseException ignored) {
                // Try the next format.
            }
        }
        return Optional.empty();
    }

    static String stamp(Instant at) {
        return at == null ? "–" : STAMP.format(at.atZone(ZoneId.systemDefault()));
    }

    static String day(EventTiming timing) {
        return timing.dated() ? DAY.format(timing.date()) : "unbekannt";
    }

    /** Market phase, and a documented time in the market's zone and in local time; the source's wording without a date. */
    static String time(EventTiming timing) {
        if (!timing.dated()) return timing.rawText().isEmpty() ? "" : "Quelle: „" + timing.rawText() + "“";
        if (timing.exactTime() != null) {
            ZoneId local = ZoneId.systemDefault();
            String own = CLOCK.format(timing.exactTime()) + " " + city(timing.marketZone());
            if (local.equals(timing.marketZone())) return own;
            var converted = timing.exactIn(local).orElseThrow();
            String shifted = converted.toLocalDate().equals(timing.date()) ? "" : " (" + DATE.format(converted.toLocalDate()) + ")";
            return CLOCK.format(converted) + " " + city(local) + shifted + " · " + own;
        }
        return timing.phase().label() + (timing.phase().known() ? " (" + city(timing.marketZone()) + ")" : "");
    }

    private static String city(ZoneId zone) {
        String id = zone.getId();
        return id.substring(id.lastIndexOf('/') + 1).replace('_', ' ');
    }

    static String name(CalendarEntry entry) {
        if (entry.details() instanceof EventDetails.Economic economic) return economic.title();
        return entry.subject().name();
    }

    static String status(CalendarEntry entry) {
        String text = entry.status().label();
        if (entry.rescheduled()) text += ", zuvor " + DATE.format(entry.firstKnown().date());
        return text;
    }

    static String details(CalendarEntry entry) {
        List<String> parts = new ArrayList<>();
        if (!entry.period().isEmpty()) parts.add(entry.period());
        if (entry.details() instanceof EventDetails.Dividend dividend && dividend.amount() != null) {
            parts.add(number(dividend.amount()) + (dividend.currency().isEmpty() ? "" : " " + dividend.currency()) + " je Aktie");
        } else if (entry.details() instanceof EventDetails.Earnings earnings) {
            if (earnings.epsEstimate() != null) parts.add("EPS erwartet " + number(earnings.epsEstimate()));
            if (earnings.epsActual() != null) parts.add("EPS gemeldet " + number(earnings.epsActual()));
            earnings.epsSurprise().ifPresent(value -> parts.add("Abweichung " + signed(value)));
            if (earnings.revenueEstimate() != null) parts.add("Umsatz erwartet " + large(earnings.revenueEstimate()));
            if (earnings.revenueActual() != null) parts.add("Umsatz gemeldet " + large(earnings.revenueActual()));
        } else if (entry.details() instanceof EventDetails.Economic economic) {
            if (economic.previous() != null) parts.add("Vorher " + reading(economic.previous()));
            if (economic.consensus() != null) parts.add("Konsens " + reading(economic.consensus()));
            if (economic.actual() != null) parts.add("Ist " + reading(economic.actual()));
            economic.surprise().ifPresent(value -> parts.add("Abweichung " + signed(value)));
        }
        return String.join(" · ", parts);
    }

    private static String reading(EventDetails.Reading reading) {
        return number(reading.value()) + (reading.unit().isEmpty() ? "" : " " + reading.unit());
    }

    static String marketCap(EventSubject subject) {
        return subject.marketCap() == null ? "" : large(subject.marketCap()) + (subject.marketCapCurrency().isEmpty() ? "" : " " + subject.marketCapCurrency());
    }

    static String source(CalendarEntry entry) {
        String text = entry.source().name() + " · bekannt seit " + stamp(entry.firstKnownAt());
        if (!entry.phaseSource().isEmpty()) text += " · Tageszeit von " + entry.phaseSource();
        return text;
    }

    static String tooltip(CalendarEntry entry) {
        List<String> lines = new ArrayList<>();
        lines.add(entry.kind().label() + " · " + entry.subject().display() + (entry.subject().name().isEmpty() ? "" : " · " + entry.subject().name()));
        lines.add("Termin: " + day(entry.timing()) + " " + time(entry.timing()) + " · " + entry.status().label());
        if (!entry.timing().rawText().isEmpty()) lines.add("Angabe der Quelle: „" + entry.timing().rawText() + "“");
        if (entry.timing().dated() && entry.timing().exactTime() == null) lines.add("Keine Uhrzeit belegt.");
        if (entry.previous() != null) lines.add("Zuvor: " + day(entry.previous()) + " " + time(entry.previous()));
        lines.add("Quellen: " + String.join(", ", entry.sources().stream().map(source -> source.name() + " (" + stamp(source.observedAt()) + ")").toList()));
        if (entry.conflicting()) lines.add("Widerspruch: " + entry.conflict());
        if (!entry.subject().industry().isEmpty()) lines.add("Branche: " + entry.subject().industry());
        return String.join("\n", lines);
    }

    private static final DecimalFormatSymbols SYMBOLS = DecimalFormatSymbols.getInstance(Locale.GERMANY);

    static String number(BigDecimal value) {
        return new DecimalFormat("#,##0.####", SYMBOLS).format(value);
    }

    private static String signed(BigDecimal value) {
        return (value.signum() > 0 ? "+" : "") + number(value);
    }

    /** 38.250.000.000 → "38,3 Mrd." */
    static String large(BigDecimal value) {
        BigDecimal absolute = value.abs();
        String[] units = {" Bio.", " Mrd.", " Mio."};
        BigDecimal[] steps = {new BigDecimal("1000000000000"), new BigDecimal("1000000000"), new BigDecimal("1000000")};
        for (int index = 0; index < steps.length; index++) {
            if (absolute.compareTo(steps[index]) >= 0) {
                return new DecimalFormat("#,##0.#", SYMBOLS).format(value.divide(steps[index], 1, RoundingMode.HALF_UP)) + units[index];
            }
        }
        return number(value);
    }
}
