package demo.ui.fx.world;

import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;

/** The wording of the globe's overlays; plain strings, so it is testable without a toolkit. */
final class WorldText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("EEE dd.MM.yyyy · HH:mm", Locale.GERMANY);

    private WorldText() {
    }

    /** Date and time at the user's place plus UTC, e.g. {@code "Di. 22.12.2026 · 15:30 · 14:30 UTC"}. */
    static String clock(Instant now, ZoneId zone) {
        return CLOCK.format(now.atZone(zone)) + " · " + TIME.format(now.atZone(ZoneOffset.UTC)) + " UTC";
    }

    /** What the exchange does right now and when that changes, in the exchange's local time. */
    static String session(MarketCentre centre, Instant now) {
        MarketCentre.Session session = centre.sessionAt(now);
        ZoneId zone = centre.calendar().zone();
        ZonedDateTime change = session.nextChange().atZone(zone);
        return switch (session.phase()) {
            case OPEN -> "offen bis " + TIME.format(change);
            case BREAK -> "Mittagspause bis " + TIME.format(change);
            case CLOSED -> {
                boolean today = change.toLocalDate().equals(now.atZone(zone).toLocalDate());
                yield "geschlossen · öffnet " + (today ? "um " + TIME.format(change) : DAY_TIME.format(change))
                        + " (" + span(Duration.between(now, session.nextChange())) + ")";
            }
        };
    }

    /** The local time at the exchange, with a note where the calendar knows no holidays. */
    static String localTime(MarketCentre centre, Instant now) {
        String text = "Ortszeit " + TIME.format(now.atZone(centre.calendar().zone()));
        return centre.calendar().holidaysKnown() ? text : text + " · Feiertage nicht hinterlegt";
    }

    /** How many trading places of a region are open, e.g. {@code "Europa & Afrika · 4 von 5 offen"}. */
    static String region(MarketRegion region, List<MarketCentre> centres, Instant now) {
        long total = centres.stream().filter(centre -> centre.region() == region).count();
        return region.label() + " · " + openIn(region, centres, now) + " von " + total + " offen";
    }

    static long openIn(MarketRegion region, List<MarketCentre> centres, Instant now) {
        return centres.stream().filter(centre -> centre.region() == region && centre.sessionAt(now).open()).count();
    }

    /** A waiting time in its two largest units, e.g. {@code "in 3 h 20 min"}. */
    static String span(Duration duration) {
        long minutes = Math.max(0, (duration.getSeconds() + 59) / 60);
        long days = minutes / (24 * 60);
        long hours = minutes / 60 % 24;
        long rest = minutes % 60;
        if (days > 0) return "in " + days + " T" + (hours > 0 ? " " + hours + " h" : "");
        if (hours > 0) return "in " + hours + " h" + (rest > 0 ? " " + rest + " min" : "");
        return "in " + rest + " min";
    }
}
