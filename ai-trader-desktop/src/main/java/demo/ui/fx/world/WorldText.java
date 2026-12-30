package demo.ui.fx.world;

import com.aresstack.aitrader.application.world.WorldNews;
import com.aresstack.aitrader.domain.world.MarketCentre;
import com.aresstack.aitrader.domain.world.MarketRegion;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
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

    /** How much of the news could be put on the map, e.g. {@code "Meldungen · 14 von 37 verortet, 6 Länder"}. */
    static String news(WorldNews news) {
        if (news.total() == 0) return "Meldungen · keine geladen";
        if (news.placed() == 0) return "Meldungen · " + news.total() + ", keine nennt ein Land";
        int countries = news.byCountry().size();
        return "Meldungen · " + news.placed() + " von " + news.total() + " verortet, " + countries
                + (countries == 1 ? " Land" : " Länder");
    }

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("EEE dd.MM.", Locale.GERMANY);

    /** The news line for a moment in the past or with a reason why nothing is shown. */
    static String news(WorldNews news, int days, String problem) {
        if (news.total() > 0) return news(news);
        String none = "Meldungen · keine in " + days + " Tagen";
        return problem == null || problem.isBlank() ? none : none + " (" + problem + ")";
    }

    /**
     * How many countries have an index move on the day, e.g. {@code "Kurse · 28 von 33 Leitindizes · Stand Mo. 28.12."}.
     *
     * @param total   indexes the globe knows
     * @param loading true while the first read is still under way
     */
    static String markets(com.aresstack.aitrader.application.world.WorldMarkets markets, java.time.LocalDate day,
                          int total, boolean loading, boolean future) {
        if (future) return "Kurse · für die Zukunft gibt es keine";
        var moves = markets.moves(day);
        if (moves.isEmpty()) {
            if (loading) return "Kurse · werden geladen" + (markets.asked() > 0 ? ", " + markets.asked() + " von " + total : "");
            if (markets.byCountry().isEmpty()) {
                return "Kurse · keine geladen" + (markets.failure().isEmpty() ? " (nicht verbunden?)" : " (" + markets.failure() + ")");
            }
            return "Kurse · reichen nicht bis " + DAY.format(day);
        }
        java.time.LocalDate newest = moves.stream().map(com.aresstack.aitrader.application.world.WorldMarkets.Move::session)
                .max(java.util.Comparator.naturalOrder()).orElse(day);
        return "Kurse · " + moves.size() + " von " + total + " Leitindizes · Stand " + DAY.format(newest)
                + (loading ? " · lädt" : "");
    }

    /** An index move in one line, e.g. {@code "DAX  20.402,10  +1,00 %"}. */
    static String move(com.aresstack.aitrader.application.world.WorldMarkets.Move move) {
        return move.index().name() + "  " + number(move.close()) + "  " + percent(move.percent());
    }

    /** Whether the day of an index move is over, still trading, or not known to the globe. */
    enum DayState { CLOSED, RUNNING, UNKNOWN }

    /** Which day the move belongs to and what it is measured against. */
    static String moveNote(com.aresstack.aitrader.application.world.WorldMarkets.Move move) {
        return moveNote(move, DayState.CLOSED);
    }

    /**
     * Which day the move belongs to and what it is measured against. Only a day that is over has a close; while
     * the exchange trades the figure is the state of the running day.
     */
    static String moveNote(com.aresstack.aitrader.application.world.WorldMarkets.Move move, DayState state) {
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

    private static String number(java.math.BigDecimal value) {
        return String.format(Locale.GERMANY, "%,.2f", value);
    }

    /** An economic release in one line, e.g. {@code "Di. 29.12. 14:30 · Verbrauchervertrauen"}. */
    static String release(com.aresstack.aitrader.application.events.CalendarEntry entry) {
        String when = DAY.format(entry.timing().date())
                + (entry.timing().exactTime() == null ? "" : " " + TIME.format(entry.timing().exactTime()));
        String title = entry.details() instanceof com.aresstack.aitrader.domain.events.EventDetails.Economic economic
                && !economic.title().isEmpty() ? economic.title() : entry.kind().label();
        return when + " · " + title;
    }

    /** How many releases the coming days hold, e.g. {@code "Termine · 5 in 7 Tagen, 2 Länder"}. */
    static String events(com.aresstack.aitrader.application.world.WorldEvents events, int days, boolean known) {
        if (!known) return "Termine · kein Kalender";
        if (events.total() == 0) return "Termine · keine in " + days + " Tagen";
        int countries = events.byCountry().size();
        return "Termine · " + events.total() + " in " + days + " Tagen, " + countries + (countries == 1 ? " Land" : " Länder");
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

    /** When a headline appeared: the time today, weekday and time within a week, else the date. */
    static String headlineTime(Instant time, Instant now, ZoneId zone) {
        if (time == null) return "";
        ZonedDateTime local = time.atZone(zone);
        if (local.toLocalDate().equals(now.atZone(zone).toLocalDate())) return TIME.format(local);
        if (Duration.between(time, now).toDays() < 6) return DAY_TIME.format(local);
        return DateTimeFormatter.ofPattern("dd.MM.", Locale.GERMANY).format(local);
    }

    /**
     * How strongly a country is coloured for its number of headlines, between 0 (none) and 1 (the most of all).
     * The square root keeps a country with two headlines visible beside one with forty.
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

    /** The same for a narrow window, e.g. {@code "Europa 4/5"}. */
    static String regionBrief(MarketRegion region, List<MarketCentre> centres, Instant now) {
        String name = switch (region) {
            case ASIA_PACIFIC -> "Asien";
            case EUROPE_AFRICA -> "Europa";
            case AMERICAS -> "Amerika";
        };
        return name + " " + openIn(region, centres, now) + "/" + centres.stream().filter(centre -> centre.region() == region).count();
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
