package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.CalendarItem;
import com.aresstack.aitrader.application.events.CalendarItems;
import com.aresstack.aitrader.application.events.CalendarText;
import com.aresstack.aitrader.application.events.EconomicTopics;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventPhrases;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.GermanMoment;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.world.WorldCase;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * What the running events are heading for: the next rate decision, the election, the day a tariff takes effect, the
 * next figures about prices or jobs. Politics comes from {@link WorldDates}, figures from the event calendar as far as
 * it has read ahead; which figures belong to an event stands with the event in {@code topics.txt}.
 */
public final class CaseDates {
    /** The calendar reads about five weeks ahead by itself; what it knows beyond that is by chance. */
    private static final int AHEAD_DAYS = 60;
    /** Anywhere, for figures the sources file under one country or another. */
    static final String ANYWHERE = "*";

    /**
     * One date ahead.
     *
     * @param first     its day, or the first day of the period in which it falls
     * @param last      the same day, or the last one of that period
     * @param moment    the documented time in Germany; null for a period
     * @param certain   false while day or period are only expected
     * @param note      what is expected of figures, "erwartet 3,1 %"; empty otherwise
     * @param meaning   what happens and why it counts
     * @param publisher whose page says so, or the calendar's sources
     * @param url       its address; empty when the calendar has none
     */
    public record Ahead(LocalDate first, LocalDate last, GermanMoment moment, String title, boolean certain, String note, String meaning,
                        String publisher, String url) {
        public boolean dayKnown() {
            return first.equals(last);
        }

        /** "am Mittwoch, 27. Januar, um 20:00 Uhr", "voraussichtlich im Juni". */
        public String when(LocalDate today) {
            String text = moment == null ? WorldDates.when(first, last, today) : EventPhrases.on(moment, today);
            return certain ? text : "voraussichtlich " + text;
        }

        /** "am Mittwoch, 27. Januar, um 20:00 Uhr: Zinsentscheid der Fed, erwartet 4,25 %". */
        public String line(LocalDate today) {
            return when(today) + ": " + title + (note.isEmpty() ? "" : ", " + note);
        }

        /** For narrow places: "27.01.27", "02–03/27". */
        public String shortDay() {
            if (dayKnown()) return BriefingText.shortDay(first);
            String until = String.format("%02d/%02d", last.getMonthValue(), last.getYear() % 100);
            return first.getMonth() == last.getMonth() && first.getYear() == last.getYear() ? until : String.format("%02d–", first.getMonthValue()) + until;
        }

        /** Where it stands among the others: a period with the middle of what is left of it, since its day may be any of them. */
        private LocalDate place(LocalDate today) {
            if (dayKnown()) return first;
            LocalDate from = first.isBefore(today) ? today : first;
            return from.plusDays(ChronoUnit.DAYS.between(from, last) / 2);
        }
    }

    private final WorldDates politics;
    private final Supplier<Optional<EventCalendar>> calendars;
    private final WorldTopics topics;
    private final HeadlinePlaces places;
    private final Clock clock;

    /** @param calendars the calendar once there is one */
    public CaseDates(WorldDates politics, Supplier<Optional<EventCalendar>> calendars, WorldTopics topics, HeadlinePlaces places, Clock clock) {
        this.politics = politics;
        this.calendars = calendars;
        this.topics = topics;
        this.places = places;
        this.clock = clock;
    }

    /** Knows no dates, for a program without a calendar. */
    public static CaseDates none(Clock clock) {
        return new CaseDates(WorldDates.none(clock), Optional::empty, new WorldTopics(List.of()), new HeadlinePlaces(List.of()), clock);
    }

    public WorldDates politics() {
        return politics;
    }

    public LocalDate today() {
        return LocalDate.now(clock.withZone(GermanMoment.ZONE));
    }

    /** What lies ahead of one event, the next first. */
    public List<Ahead> of(WorldCase worldCase) {
        return of(List.of(worldCase)).get(worldCase.id());
    }

    /** The same for several events at once, by their ids; an event without a date has an empty list. */
    public Map<String, List<Ahead>> of(Collection<WorldCase> cases) {
        LocalDate today = today();
        List<CalendarItem> items = items(today);
        Map<String, List<Ahead>> found = new LinkedHashMap<>();
        for (WorldCase worldCase : cases) found.put(worldCase.id(), of(worldCase, items, today));
        return found;
    }

    private List<Ahead> of(WorldCase worldCase, List<CalendarItem> items, LocalDate today) {
        // The same meeting may come from both sides: by its name in the calendar it is one.
        Map<String, Ahead> found = new LinkedHashMap<>();
        for (WorldDates.Entry entry : politics.ahead(worldCase, today)) {
            if (!entry.dayKnown()) {
                found.put(entry.title() + entry.first(), ahead(entry, null));
                continue;
            }
            CalendarItem known = items.stream().filter(item -> same(item, entry)).findFirst().orElse(null);
            found.put(known == null ? entry.title() + entry.first() : known.key(), ahead(entry, known));
        }
        List<WorldTopic.Figures> figures = topics.topic(worldCase.topic()).map(WorldTopic::figures).orElse(List.of());
        for (CalendarItem item : items) {
            if (item.topic() == null || figures.stream().noneMatch(wanted -> wanted.topic().equals(item.topic().id()) && covers(wanted, worldCase, item.country()))) continue;
            found.putIfAbsent(item.key(), ahead(item));
        }
        List<Ahead> sorted = new ArrayList<>(found.values());
        sorted.sort(Comparator.comparing((Ahead date) -> date.place(today)));
        return List.copyOf(sorted);
    }

    /** The dates of the coming weeks as the calendar shows them, with what it knows already; asks nobody. */
    private List<CalendarItem> items(LocalDate today) {
        return calendars.get().map(calendar -> items(calendar.entries(EventQuery.between(today, today.plusDays(AHEAD_DAYS)).ofKinds(WorldEvents.KINDS)))).orElse(List.of());
    }

    private static List<CalendarItem> items(Collection<CalendarEntry> entries) {
        return new CalendarItems(EconomicTopics.standard(), List.of(), Set.of()).of(entries);
    }

    private static boolean same(CalendarItem item, WorldDates.Entry entry) {
        return item.entries().stream().anyMatch(row -> row.kind() == entry.kind() && row.timing().dated() && row.timing().date().equals(entry.first())
                && row.subject().country().equals(entry.country()) && row.details() instanceof EventDetails.Economic named && named.title().equals(entry.title()))
                // A meeting whose rate another source lists is told by that row alone.
                || item.group() == CalendarItem.Group.CENTRAL_BANK && item.title().equals(entry.title()) && item.day().equals(GermanMoment.of(entry.timing()).orElseThrow().day());
    }

    private boolean covers(WorldTopic.Figures wanted, WorldCase worldCase, String country) {
        if (wanted.country().equals(ANYWHERE)) return true;
        Set<String> codes = HeadlinePlaces.gather(places.countries(country));
        return wanted.country().isEmpty() ? codes.stream().anyMatch(worldCase.countries()::contains) : codes.contains(wanted.country());
    }

    private static Ahead ahead(WorldDates.Entry entry, CalendarItem known) {
        GermanMoment moment = !entry.dayKnown() ? null : known != null ? known.moment() : GermanMoment.of(entry.timing()).orElseThrow();
        // Two in the afternoon in New York may be another day in Germany; the day shown is the German one.
        LocalDate first = moment == null ? entry.first() : moment.day(), last = moment == null ? entry.last() : moment.day();
        String note = known == null || entry.kind() != EventKind.CENTRAL_BANK ? "" : CalendarText.note(known);
        return new Ahead(first, last, moment, entry.title(), entry.certain(), note, entry.meaning(), entry.publisher(), entry.url());
    }

    private static Ahead ahead(CalendarItem item) {
        String url = item.entry().sources().stream().map(source -> source.url()).filter(address -> address.startsWith("http")).findFirst().orElse("");
        return new Ahead(item.day(), item.day(), item.moment(), item.title(), !item.estimated(), CalendarText.note(item), item.topic().why(),
                CalendarText.sources(item), url);
    }

    /**
     * The name under which the calendar opens a date, see {@link CalendarItem#key()}; the calendar takes it over before
     * when it has not read that far ahead yet. Empty for a mere period and without a calendar. Not for the interface thread.
     */
    public String key(Ahead date) {
        EventCalendar calendar = calendars.get().orElse(null);
        if (calendar == null || !date.dayKnown()) return "";
        // The day at the place itself may be the one before or after the German one.
        EventQuery around = EventQuery.between(date.first().minusDays(1), date.first().plusDays(1)).ofKinds(WorldEvents.KINDS);
        calendar.refresh(around, politics.name()::equals);
        return items(calendar.entries(around)).stream().filter(item -> item.title().equals(date.title()) && item.day().equals(date.first()))
                .findFirst().map(CalendarItem::key).orElse("");
    }
}
