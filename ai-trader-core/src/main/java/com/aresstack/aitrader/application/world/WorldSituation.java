package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.SourceState;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * What the application knows about the world right now, without a window: its news with the countries they are about, the
 * economic releases by country and the countries' lead indexes. The globe, the advisors and every other window read it
 * here, so an advisor is told what the user sees, whether the Weltlage window is open or not.
 *
 * <p>The news are those of {@link WorldHeadlines}, the same ones the news window shows; no question about them asks a
 * source. Prices and dates are read when they are asked for and kept for a few minutes, so call from a worker thread.
 */
public final class WorldSituation {
    private static final Duration MARKET_AGE = Duration.ofMinutes(5);
    private static final Duration EVENT_AGE = Duration.ofMinutes(15);
    private static final int SESSIONS = 30;
    private static final Comparator<Report> NEWEST_FIRST = Comparator.comparing((Report report) -> report.headline().time(),
            Comparator.nullsFirst(Comparator.<Instant>naturalOrder())).reversed();

    /**
     * One headline with where it belongs and where it was read.
     *
     * @param countries ISO codes of the countries it names; empty when it names none
     * @param url       address at the publisher; empty when the source gives none, as the broker's headlines do
     * @param carriedBy the sources that carried it, e.g. "comdirect, Bundesbank"
     * @param code      the short name its text can be asked for by; empty when it has none
     */
    public record Report(NewsHeadline headline, Set<String> countries, String url, String carriedBy, String code) {
    }

    /**
     * The headlines of a period.
     *
     * @param reports newest first
     * @param sources one line per source: what it delivered or why it delivered nothing
     * @param state   how new they are and which sources do not answer right now, in whole sentences
     * @param readAt  when something last came in
     */
    public record News(List<Report> reports, List<String> sources, String state, Instant readAt) {
    }

    /** One date with the countries it belongs to; empty when its source names a place nobody knows. */
    public record Release(CalendarEntry entry, Set<String> countries) {
    }

    /**
     * The dates of a period.
     *
     * @param releases earliest first
     * @param calendar false when the application has no calendar at all
     * @param problems one line per calendar source that failed or delivered nothing
     */
    public record Releases(List<Release> releases, boolean calendar, List<String> problems) {
    }

    private final Clock clock;
    private final List<LeadIndex> indexes;
    private final HeadlinePlaces places;
    private final WorldMarketSource marketSource;
    private final WorldHeadlines headlines;
    private final Supplier<Optional<EventCalendar>> calendars;
    private final Map<String, Instant> eventsAsked = new ConcurrentHashMap<>();
    private final Object newsLock = new Object();
    private final Object marketLock = new Object();

    /** What was read last, and the same with its countries. */
    private WorldHeadlines.Reading read;
    private News news;
    private WorldMarkets markets;
    private Instant marketsReadAt;

    /** @param calendars the event calendar, empty while the application has none */
    public WorldSituation(Clock clock, List<LeadIndex> indexes, HeadlinePlaces places, WorldMarketSource marketSource, WorldHeadlines headlines,
                          Supplier<Optional<EventCalendar>> calendars) {
        this.clock = clock;
        this.indexes = List.copyOf(indexes);
        this.places = places;
        this.marketSource = marketSource;
        this.headlines = headlines;
        this.calendars = calendars;
    }

    public Clock clock() {
        return clock;
    }

    public List<LeadIndex> indexes() {
        return indexes;
    }

    /** Every headline there is, newest first; the same answer as before as long as nothing changed. */
    public News news() {
        synchronized (newsLock) {
            WorldHeadlines.Reading now = headlines.read();
            if (now.equals(read)) return news;
            // Finding the countries takes longest, and most headlines were there before.
            Map<NewsHeadline, Set<String>> known = news == null ? Map.of()
                    : news.reports().stream().collect(Collectors.toMap(Report::headline, Report::countries, (one, same) -> one, HashMap::new));
            news = new News(now.items().stream().map(item -> report(item, known.get(item.headline()))).toList(), now.sources(), now.state(),
                    now.readAt() == null ? clock.instant() : now.readAt());
            read = now;
            return news;
        }
    }

    /**
     * The headlines between two moments, also those of earlier weeks the program kept.
     *
     * @param since null for no lower bound
     * @param until null for no upper bound; with a bound a headline without a time is left out, because nobody
     *              knows whether it was out by then
     */
    public News news(Instant since, Instant until) {
        News all = news();
        List<Report> within = all.reports().stream().filter(report -> {
            Instant time = report.headline().time();
            if (time != null && since != null && time.isBefore(since)) return false;
            return until == null || (time != null && !time.isAfter(until));
        }).toList();
        List<Report> earlier = since == null ? List.of() : earlier(since, until, within);
        return new News(earlier.isEmpty() ? within : Stream.concat(within.stream(), earlier.stream()).sorted(NEWEST_FIRST).toList(), all.sources(), all.state(), all.readAt());
    }

    /** What was put away of the period, without what is there already because somebody asked for the news of one security. */
    private List<Report> earlier(Instant since, Instant until, List<Report> there) {
        Instant complete;
        synchronized (newsLock) {
            complete = read.since();
        }
        Instant end = until != null && until.isBefore(complete) ? until : complete;
        if (!since.isBefore(end)) return List.of();
        Set<String> known = there.stream().map(report -> report.headline().id()).collect(Collectors.toSet());
        return headlines.earlier(since, end).stream().filter(item -> !known.contains(item.headline().id())).map(item -> report(item, null)).toList();
    }

    /** @param known the countries it was found to name before; null when nobody looked yet */
    private Report report(WorldHeadlines.Item item, Set<String> known) {
        return new Report(item.headline(), known != null ? known : Set.copyOf(WorldNews.countries(item.headline(), places)), item.url(), item.carriedBy(), item.code());
    }

    /**
     * The dates between two days: economic releases, central banks and politics. The calendar's sources are asked for
     * the period first, at most every quarter of an hour, so the answer does not depend on which window happened to
     * load what.
     */
    public Releases releases(LocalDate from, LocalDate to) {
        Optional<EventCalendar> found = calendars.get();
        if (found.isEmpty()) return new Releases(List.of(), false, List.of());
        EventCalendar calendar = found.get();
        List<String> problems = new ArrayList<>();
        String key = from + ".." + to;
        Instant now = clock.instant();
        Instant asked = eventsAsked.get(key);
        if (calendar.hasSources() && (asked == null || Duration.between(asked, now).compareTo(EVENT_AGE) >= 0)) {
            eventsAsked.put(key, now);
            try {
                calendar.refresh(EventQuery.between(from, to).ofKinds(WorldEvents.KINDS));
            } catch (RuntimeException unreachable) {
                problems.add("Kalenderquellen nicht gelesen" + reason(unreachable));
            }
        }
        for (SourceState state : calendar.sourceStates()) {
            if (state.status() != SourceState.Status.OK && !state.message().isBlank()) {
                problems.add(state.name() + ": " + state.message());
            }
        }
        return new Releases(known(calendar, from, to), true, List.copyOf(problems));
    }

    /** The same from what the calendar holds already; does not ask its sources and does not wait. */
    public Releases knownReleases(LocalDate from, LocalDate to) {
        return calendars.get().map(calendar -> new Releases(known(calendar, from, to), true, List.of()))
                .orElseGet(() -> new Releases(List.of(), false, List.of()));
    }

    private List<Release> known(EventCalendar calendar, LocalDate from, LocalDate to) {
        List<Release> releases = new ArrayList<>();
        for (CalendarEntry entry : calendar.entries(EventQuery.between(from, to))) {
            if (!WorldEvents.KINDS.contains(entry.kind()) || !entry.timing().dated()) continue;
            releases.add(new Release(entry, Set.copyOf(WorldEvents.countries(entry, places))));
        }
        releases.sort(Comparator.comparing((Release release) -> release.entry().timing().date())
                .thenComparing(release -> release.entry().timing().exactTime(), Comparator.nullsLast(Comparator.naturalOrder())));
        return List.copyOf(releases);
    }

    /** The lead indexes' daily closes, read again from the price history at most every few minutes. */
    public WorldMarkets markets() {
        synchronized (marketLock) {
            Instant now = clock.instant();
            if (markets != null && Duration.between(marketsReadAt, now).compareTo(MARKET_AGE) < 0) return markets;
            WorldMarkets read = WorldMarkets.read(indexes, marketSource, SESSIONS, null);
            // A later read must not blank what an earlier one found.
            if (markets == null || !read.byCountry().isEmpty() || markets.byCountry().isEmpty()) markets = read;
            marketsReadAt = now;
            return markets;
        }
    }

    private static String reason(RuntimeException failure) {
        String message = failure.getMessage();
        return message == null || message.isBlank() ? "" : " (" + message + ")";
    }
}
