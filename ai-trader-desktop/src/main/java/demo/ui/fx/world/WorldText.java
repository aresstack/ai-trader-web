package demo.ui.fx.world;

import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.application.world.WorldEvents;
import com.aresstack.aitrader.application.world.WorldMarkets;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/** The wording of the globe's overlays; plain strings, so it is testable without a toolkit. */
final class WorldText {
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY_TIME = DateTimeFormatter.ofPattern("EEE HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("EEE dd.MM.yyyy · HH:mm", Locale.GERMANY);
    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE dd.MM.", Locale.GERMANY);

    private WorldText() {
    }

    /**
     * How many countries have an index move on the day, e.g. {@code "28 von 33 Leitindizes · Stand Mo. 28.12."}, or why
     * there is none.
     *
     * @param total   indexes the globe knows
     * @param loading true while the first read is still under way
     */
    static String markets(WorldMarkets markets, LocalDate day, int total, boolean loading, boolean future) {
        if (future) return "Für die Zukunft gibt es keine Kurse";
        var moves = markets.moves(day);
        if (moves.isEmpty()) {
            if (loading) return "Leitindizes werden geladen" + (markets.asked() > 0 ? ", " + markets.asked() + " von " + total : "");
            if (markets.byCountry().isEmpty()) {
                return "Keine Kurse der Leitindizes" + (markets.failure().isEmpty() ? "" : ": " + noPrice(markets.failure()));
            }
            return "Die Kurse reichen nicht bis " + DAY.format(day);
        }
        LocalDate newest = moves.stream().map(WorldMarkets.Move::session).max(Comparator.naturalOrder()).orElse(day);
        return moves.size() + " von " + total + " Leitindizes · Stand " + DAY.format(newest) + (loading ? " · lädt" : "");
    }

    /** Why a country's index has no price, in words that need no knowledge of how prices are read. */
    static String noPrice(String reason) {
        return reason.isEmpty() || reason.contains("Treffer") || reason.contains("Wertpapier") ? "comdirect liefert dazu keinen Kurs" : sentence(reason);
    }

    /** A reason in the middle of a sentence: without its full stop. */
    static String sentence(String reason) {
        return reason.strip().replaceFirst("[.!]+$", "");
    }

    /** An index move in one line, e.g. {@code "DAX  20.402,10  +1,00 %"}. */
    static String move(WorldMarkets.Move move) {
        return move.index().name() + "  " + number(move.close()) + "  " + percent(move.percent());
    }

    /** Whether the day of an index move is over, still trading, or not known to the globe. */
    enum DayState { CLOSED, RUNNING, UNKNOWN }

    /** Which day the move belongs to and what it is measured against. */
    static String moveNote(WorldMarkets.Move move) {
        return moveNote(move, DayState.CLOSED);
    }

    /**
     * Which day the move belongs to and what it is measured against. Only a day that is over has a close; while
     * the exchange trades the figure is the state of the running day.
     */
    static String moveNote(WorldMarkets.Move move, DayState state) {
        String day = switch (state) {
            case CLOSED -> "Schluss " + DAY.format(move.session());
            case RUNNING -> "Stand " + DAY.format(move.session()) + ", Handel läuft";
            case UNKNOWN -> "Stand " + DAY.format(move.session());
        };
        String text = day + " · Vortag " + number(move.previousClose());
        return move.index().note().isEmpty() ? text : text + " · " + move.index().note();
    }

    static String percent(double percent) {
        return String.format(Locale.GERMANY, "%+.2f %%", percent);
    }

    /** A price move where there is little room, e.g. {@code "+0,8 %"}. */
    static String rounded(double percent) {
        return direction(percent) == 0 ? "0,0\u00a0%" : String.format(Locale.GERMANY, "%+.1f\u00a0%%", percent);
    }

    /** 1 up, -1 down, 0 when nothing of the move is left with one digit. */
    static int direction(double percent) {
        return Math.abs(percent) < 0.05 ? 0 : percent > 0 ? 1 : -1;
    }

    /** "heute" for the running day, else its date: "am Di. 29.12.". */
    static String onDay(LocalDate day, LocalDate today) {
        return day.equals(today) ? "heute" : "am " + DAY.format(day);
    }

    private static String number(BigDecimal value) {
        return String.format(Locale.GERMANY, "%,.2f", value);
    }

    /**
     * A date of a country in one line with its time in Germany, e.g. {@code "Heute 16:00 · US-Verbrauchervertrauen"}.
     *
     * @param today null while the globe shows another day
     */
    static String date(CalendarItem item, LocalDate today) {
        LocalDate day = item.day();
        String when = day.equals(today) ? "Heute" : today != null && day.equals(today.plusDays(1)) ? "Morgen" : DAY.format(day);
        String clock = item.moment().shortText();
        return when + (clock.isEmpty() ? "" : " " + clock) + " · " + item.title();
    }

    /** "erwartet 48,9", or what came out; empty for dates without figures, whose title says it all. */
    static String expected(CalendarItem item) {
        return item.group() == CalendarItem.Group.POLITICS ? "" : CalendarText.note(item);
    }

    /** How many releases the coming days hold, e.g. {@code "5 Termine in 7 Tagen, 2 Länder"}. */
    static String events(WorldEvents events, int days, boolean known) {
        if (!known) return "Es ist kein Kalender eingerichtet";
        if (events.total() == 0) return "Keine Termine in den nächsten " + days + " Tagen";
        int countries = events.byCountry().size();
        return events.total() + (events.total() == 1 ? " Termin in " : " Termine in ") + days + " Tagen, " + countries + (countries == 1 ? " Land" : " Länder");
    }

    /** The moment the timeline shows, e.g. {@code "Di. 22.12. 15:30 · 6 Tage zurück"}; "jetzt" when it follows the clock. */
    static String shown(Instant shown, Instant now, ZoneId zone, boolean live) {
        if (live) return "jetzt";
        long hours = Duration.between(now, shown).toHours();
        long days = Math.round(Math.abs(hours) / 24.0);
        String distance = Math.abs(hours) < 24 ? Math.abs(hours) + " h" : days + (days == 1 ? " Tag" : " Tage");
        return DAY_TIME.format(shown.atZone(zone)).replaceFirst(" ", " " + DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY)
                .format(shown.atZone(zone)) + " ") + " · " + distance + (hours < 0 ? " zurück" : " voraus");
    }

    /**
     * How strongly a country is coloured for its number of events or dates, between 0 (none) and 1 (the most of all).
     * The square root keeps a country with two of them visible beside one with forty.
     */
    static double heat(int count, int most) {
        if (count <= 0 || most <= 0) return 0;
        return Math.min(1.0, 0.3 + 0.7 * Math.sqrt(count / (double) most));
    }

    /** Date and time at the user's place, e.g. {@code "Di. 22.12.2026 · 15:30"}. */
    static String clock(Instant now, ZoneId zone) {
        return CLOCK.format(now.atZone(zone));
    }

    /** "1 laufender Vorgang", "3 laufende Vorgänge". */
    static String events(int count) {
        return count == 0 ? "Kein laufender Vorgang" : count == 1 ? "1 laufender Vorgang" : count + " laufende Vorgänge";
    }

    /** What the exchange does right now and when that changes, in German time: New York opens at half past three here. */
    static String session(MarketCentre centre, Instant now) {
        MarketCentre.Session session = centre.sessionAt(now);
        ZoneId zone = GermanMoment.ZONE;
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
