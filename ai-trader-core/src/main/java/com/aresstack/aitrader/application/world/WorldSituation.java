package com.aresstack.aitrader.application.world;

import com.aresstack.aitrader.application.events.CalendarEntry;
import com.aresstack.aitrader.application.events.EventCalendar;
import com.aresstack.aitrader.application.events.EventQuery;
import com.aresstack.aitrader.application.events.SourceState;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.world.LeadIndex;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What the application knows about the world right now, without a window: the headlines of the broker and of the
 * additional sources with the countries they are about, the economic releases by country and the countries' lead
 * indexes. It reads the same sources as the globe, so an advisor is told what the user sees there, whether the
 * Weltlage window is open or not.
 *
 * <p>Every read blocks and keeps its answer for a few minutes; call from a worker thread. A source that fails
 * leaves what was read before untouched and is named with its reason.
 */
public final class WorldSituation {
    /** How far back headlines are kept, as far as the globe's timeline reaches. */
    public static final int NEWS_DAYS = 33;
    private static final Duration NEWS_AGE = Duration.ofMinutes(5);
    private static final Duration MARKET_AGE = Duration.ofMinutes(5);
    private static final Duration EVENT_AGE = Duration.ofMinutes(15);
    private static final int SESSIONS = 30;

    /**
     * One headline with where it belongs and where it was read.
     *
     * @param countries ISO codes of the countries it names; empty when it names none
     * @param url       address at the publisher; empty when the source gives none, as the broker's headlines do
     * @param carriedBy the sources that carried it, e.g. "comdirect, Bundesbank"
     */
    public record Report(NewsHeadline headline, Set<String> countries, String url, String carriedBy) {
    }

    /**
     * The headlines of a period.
     *
     * @param reports newest first
     * @param sources one line per source: what it delivered or why it delivered nothing
     * @param readAt  when the sources were last read
     */
    public record News(List<Report> reports, List<String> sources, Instant readAt) {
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
    private final Function<Instant, List<NewsHeadline>> brokerNews;
    private final Supplier<CombinedNews> moreNews;
    private final Supplier<Optional<EventCalendar>> calendars;
    private final Map<String, Instant> eventsAsked = new ConcurrentHashMap<>();
    private final Object newsLock = new Object();
    private final Object marketLock = new Object();

    private News news;
    private WorldMarkets markets;
    private Instant marketsReadAt;

    /**
     * @param brokerNews the broker's headlines since a moment; may throw while there is no connection
     * @param moreNews   the additional news sources, null inside while none are installed
     * @param calendars  the event calendar, empty while the application has none
     */
    public WorldSituation(Clock clock, List<LeadIndex> indexes, HeadlinePlaces places, WorldMarketSource marketSource,
                          Function<Instant, List<NewsHeadline>> brokerNews, Supplier<CombinedNews> moreNews,
                          Supplier<Optional<EventCalendar>> calendars) {
        this.clock = clock;
        this.indexes = List.copyOf(indexes);
        this.places = places;
        this.marketSource = marketSource;
        this.brokerNews = brokerNews;
        this.moreNews = moreNews;
        this.calendars = calendars;
    }

    public Clock clock() {
        return clock;
    }

    public List<LeadIndex> indexes() {
        return indexes;
    }

    /** Every headline kept, newest first, read again from the sources at most every few minutes. */
    public News news() {
        synchronized (newsLock) {
            Instant now = clock.instant();
            if (news != null && Duration.between(news.readAt(), now).compareTo(NEWS_AGE) < 0) return news;
            News read = readNews(now);
            // A read that brought nothing does not wipe what an earlier one found; its source lines say why.
            if (read.reports().isEmpty() && news != null && !news.reports().isEmpty()) {
                List<String> sources = new ArrayList<>(read.sources());
                sources.add("Gezeigt wird der letzte gültige Stand.");
                read = new News(news.reports(), sources, now);
            }
            news = read;
            return news;
        }
    }

    /**
     * The headlines between two moments.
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
        return new News(within, all.sources(), all.readAt());
    }

    private News readNews(Instant now) {
        Instant since = now.minus(Duration.ofDays(NEWS_DAYS));
        List<String> sources = new ArrayList<>();
        List<NewsHeadline> broker = List.of();
        NewsSourceState brokerState;
        try {
            broker = brokerNews.apply(since);
            brokerState = NewsSourceState.ok(now);
            sources.add("Broker: " + broker.size() + " Meldungen");
        } catch (RuntimeException unreachable) {
            brokerState = NewsSourceState.off("");
            sources.add("Broker: nicht erreichbar" + reason(unreachable));
        }
        List<Report> reports = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        CombinedNews combined = moreNews.get();
        if (combined == null) {
            for (NewsHeadline headline : broker) {
                if (seen.add(headline.id())) reports.add(report(headline, "", "Broker"));
            }
        } else {
            try {
                CombinedNews.Result result = combined.combine(broker, brokerState, null);
                for (NewsEntry entry : result.entries()) {
                    if (!seen.add(entry.id())) continue;
                    Set<String> carriers = new LinkedHashSet<>();
                    entry.evidence().forEach(evidence -> carriers.add(combined.labelOf(evidence.provider())));
                    reports.add(report(entry.headline(), entry.url(), String.join(", ", carriers)));
                }
                result.sources().forEach(source -> sources.add(source.describe()));
            } catch (RuntimeException unreadable) {
                sources.add("Zusatzquellen: nicht gelesen" + reason(unreadable));
                for (NewsHeadline headline : broker) {
                    if (seen.add(headline.id())) reports.add(report(headline, "", "Broker"));
                }
            }
        }
        reports.sort(Comparator.comparing((Report report) -> report.headline().time() == null ? Instant.MIN
                : report.headline().time()).reversed());
        return new News(List.copyOf(reports), List.copyOf(sources), now);
    }

    private Report report(NewsHeadline headline, String url, String carriedBy) {
        return new Report(headline, Set.copyOf(WorldNews.countries(headline, places)), url == null ? "" : url, carriedBy);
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
