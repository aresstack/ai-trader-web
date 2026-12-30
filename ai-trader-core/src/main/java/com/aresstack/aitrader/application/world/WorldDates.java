package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.EventCalendarSource;
import com.aresstack.aitrader.application.events.EventCoverage;
import com.aresstack.aitrader.application.events.EventFeed;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;
import com.aresstack.aitrader.domain.events.MarketPhase;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.TextStyle;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Supplier;

/**
 * The dates of central banks and politics that are known long ahead: rate decisions, elections, summits, the days on
 * which tariffs and laws take effect. No provider lists them for nothing, so they are looked up by hand, each with the
 * page it stands on, and shipped as {@code politics-dates.tsv}. As a source of the event calendar they appear wherever
 * dates do; what has only a period and no day yet stays out of the calendar and is told with the events it belongs to.
 */
public final class WorldDates implements EventCalendarSource {
    /** The name the calendar knows them by; it also stands in the saved calendar, so it stays as it is. */
    public static final String NAME = "Politik-Kalender";
    private static final String RESOURCE = "politics-dates.tsv";
    private static final int COLUMNS = 10;

    /**
     * One date.
     *
     * @param first     its day, or the first day of the period in which it falls
     * @param last      the same day, or the last one of that period
     * @param time      the documented time at the place itself; null when there is none
     * @param zone      the time zone of that place
     * @param country   German name as the calendar writes it, "USA und China" for two
     * @param certain   false while the day or the period is only expected
     * @param cases     the events it belongs to: "fed", "wahl@FR"
     * @param meaning   what happens and why it counts, in plain German
     * @param publisher whose page says so
     */
    public record Entry(LocalDate first, LocalDate last, LocalTime time, ZoneId zone, EventKind kind, String country, String title,
                        boolean certain, Set<String> cases, String meaning, String publisher, String url) {
        public Entry {
            if (last.isBefore(first)) throw new IllegalArgumentException("Zeitraum endet vor seinem Beginn: " + title);
            cases = Set.copyOf(cases);
        }

        /** False while only the period is known. */
        public boolean dayKnown() {
            return first.equals(last);
        }

        /** Its day, and the time as far as one is documented. */
        public EventTiming timing() {
            EventTiming timing = time == null ? EventTiming.on(first, MarketPhase.UNKNOWN, GermanMoment.ZONE) : EventTiming.at(first, time, zone);
            return timing.withRawText(meaning);
        }

        public boolean belongsTo(WorldCase worldCase) {
            return cases.contains(worldCase.id()) || cases.contains(worldCase.topic());
        }

        private MarketEvent event(EventSource source) {
            return new MarketEvent(kind, EventSubject.country(country), timing(), certain ? EventStatus.CONFIRMED : EventStatus.ESTIMATED, source, "",
                    new EventDetails.Economic(title, null, null, null));
        }
    }

    private final String name;
    private final Supplier<List<Entry>> entries;
    private final Clock clock;

    /**
     * @param name    how the calendar calls this source
     * @param entries the dates; asked for every time, because those of the demo move along with the day
     */
    public WorldDates(String name, Supplier<List<Entry>> entries, Clock clock) {
        this.name = name;
        this.entries = entries;
        this.clock = clock;
    }

    /** The list shipped with the application. */
    public static WorldDates bundled(Clock clock) {
        List<Entry> read = read(lines());
        return new WorldDates(NAME, () -> read, clock);
    }

    /** No dates at all, for a program without a calendar. */
    public static WorldDates none(Clock clock) {
        return new WorldDates(NAME, List::of, clock);
    }

    /** Everything known, past dates and mere periods included. */
    public List<Entry> entries() {
        return entries.get();
    }

    /** What an event is heading for, the past left out. */
    public List<Entry> ahead(WorldCase worldCase, LocalDate today) {
        return entries().stream().filter(entry -> !entry.last().isBefore(today) && entry.belongsTo(worldCase)).toList();
    }

    /** What is expected between two days without a known day; the calendar cannot show it. */
    public List<Entry> withoutDay(LocalDate from, LocalDate to) {
        return entries().stream().filter(entry -> !entry.dayKnown() && !entry.first().isAfter(to) && !entry.last().isBefore(from)).toList();
    }

    // ── As a source of the calendar ─────────────────────────────

    @Override public String name() {
        return name;
    }

    /** Claims to know the whole period, so a date that was moved or called off in a later list disappears from the saved calendar. */
    @Override public EventFeed load(EventQuery query) {
        Set<EventKind> kinds = EnumSet.of(EventKind.CENTRAL_BANK, EventKind.POLITICS);
        kinds.retainAll(query.kinds());
        if (kinds.isEmpty()) return new EventFeed(List.of(), List.of(), List.of(), true, false);
        Instant now = clock.instant();
        List<MarketEvent> events = new ArrayList<>();
        for (Entry entry : entries()) {
            if (!entry.dayKnown() || !kinds.contains(entry.kind()) || entry.first().isBefore(query.from()) || entry.first().isAfter(query.to())) continue;
            events.add(entry.event(new EventSource(name, entry.url(), now)));
        }
        return new EventFeed(events, List.of(new EventCoverage(name, kinds, query.from(), query.to(), now)), List.of(), true, false);
    }

    // ── Wording ─────────────────────────────────────────────────

    /**
     * When it is, for the middle of a sentence: "am Mittwoch, 27. Januar", "im Juni", "im Februar oder März",
     * "zwischen April und November", "zwischen dem 1. September und dem 11. November".
     */
    public static String when(LocalDate first, LocalDate last, LocalDate today) {
        if (first.equals(last)) return EventPhrases.on(first, today);
        // What has begun already is only waited for until its end.
        if (!first.isAfter(today)) return "bis " + day(last, today);
        YearMonth from = YearMonth.from(first), to = YearMonth.from(last);
        boolean months = first.getDayOfMonth() == 1 && last.equals(to.atEndOfMonth());
        if (!months) return "zwischen dem " + day(first, today) + " und dem " + day(last, today);
        String year = distant(first, today) || distant(last, today) ? " " + last.getYear() : "";
        if (from.equals(to)) return "im " + month(from) + year;
        return from.plusMonths(1).equals(to) ? "im " + month(from) + " oder " + month(to) + year : "zwischen " + month(from) + " und " + month(to) + year;
    }

    private static String day(LocalDate day, LocalDate today) {
        return BriefingText.day(day, today);
    }

    /** Next year's month needs its year once it could be mistaken for this year's. */
    private static boolean distant(LocalDate day, LocalDate today) {
        return day.getYear() != today.getYear() && Math.abs(ChronoUnit.DAYS.between(today, day)) >= 180;
    }

    private static String month(YearMonth month) {
        return month.getMonth().getDisplayName(TextStyle.FULL, Locale.GERMAN);
    }

    // ── Reading ─────────────────────────────────────────────────

    private static List<String> lines() {
        try (InputStream in = WorldDates.class.getResourceAsStream(RESOURCE)) {
            if (in == null) throw new IllegalStateException("Datendatei fehlt: " + RESOURCE);
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                return reader.lines().toList();
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
    }

    /** @param lines as described at the head of {@code politics-dates.tsv} */
    public static List<Entry> read(Collection<String> lines) {
        List<Entry> read = new ArrayList<>();
        for (String line : lines) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] row = line.split("\t", -1);
            if (row.length != COLUMNS) throw new IllegalArgumentException(RESOURCE + ": " + row.length + " statt " + COLUMNS + " Spalten: " + line);
            try {
                read.add(entry(Arrays.stream(row).map(String::strip).toArray(String[]::new)));
            } catch (RuntimeException unreadable) {
                throw new IllegalArgumentException(RESOURCE + ": nicht lesbar: " + line, unreadable);
            }
        }
        return List.copyOf(read);
    }

    private static Entry entry(String[] row) {
        String[] days = row[0].split("\\.\\.");
        LocalDate first = LocalDate.parse(days[0]);
        LocalDate last = days.length == 1 ? first : LocalDate.parse(days[1]);
        String[] clock = row[1].split(" ");
        LocalTime time = row[1].isEmpty() ? null : LocalTime.parse(clock[0]);
        ZoneId zone = time == null ? GermanMoment.ZONE : ZoneId.of(clock[1]);
        EventKind kind = one(row[2], "notenbank", EventKind.CENTRAL_BANK, "politik", EventKind.POLITICS);
        boolean certain = one(row[5], "fest", true, "erwartet", false);
        Set<String> cases = row[6].isEmpty() ? Set.of() : Set.of(row[6].split("\\s+"));
        for (int column : new int[] {3, 4, 7, 8, 9}) if (row[column].isEmpty()) throw new IllegalArgumentException("Spalte " + (column + 1) + " ist leer");
        return new Entry(first, last, time, zone, kind, row[3], row[4], certain, cases, row[7], row[8], row[9]);
    }

    private static <T> T one(String word, String first, T one, String second, T other) {
        if (word.equals(first)) return one;
        if (word.equals(second)) return other;
        throw new IllegalArgumentException("„" + word + "“ ist weder „" + first + "“ noch „" + second + "“");
    }
}
