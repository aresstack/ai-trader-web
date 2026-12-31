package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.WatchlistEntry;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsExclusivity;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.function.UnaryOperator;

/**
 * News about watched values. The broker's list names the securities each headline is about, so one look at it serves every
 * value at once; no company is asked for on its own, whatever the length of the list. Headlines that say nothing (lists of
 * "stocks to watch", chart commentary, advertising) are left out.
 */
public final class WatchNews implements WatchHints.Source {
    /** Reads the headlines since a moment; blocking. */
    @FunctionalInterface
    public interface Feed {
        List<NewsHeadline> since(Instant from);
    }

    /** How long a headline is worth a hint. */
    private static final Duration FRESH = Duration.ofHours(24);
    private static final Duration JUST_NOW = Duration.ofMinutes(60);
    /** Headlines below this weight mention the company without a word about it. */
    private static final int WORTH = 3;
    /** Results, forecasts, takeovers and the like, or a report many publishers carried. */
    private static final int HEAVY = 6;

    private final Feed feed;
    private final Clock clock;
    private final Executor worker;
    private final Duration every;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Map<String, List<NewsRanking.Ranked>> known = Map.of();
    private volatile List<WatchlistEntry> followed = List.of();
    private volatile boolean online = true;
    private volatile UnaryOperator<String> language = UnaryOperator.identity();
    private Instant asked;
    private boolean asking;

    /** @param every how often the list is looked at while somebody watches */
    public WatchNews(Feed feed, Clock clock, Executor worker, Duration every) {
        this.feed = feed;
        this.clock = clock;
        this.worker = worker;
        this.every = every;
    }

    @Override public void follow(List<WatchlistEntry> entries) {
        boolean more = !followed.containsAll(entries);
        followed = entries;
        if (entries.isEmpty()) return;
        if (more) {
            synchronized (this) {
                asked = null;
            }
        }
        lookIfDue();
    }

    public void online(boolean connected) {
        online = connected;
        if (connected) lookIfDue();
    }

    /** How a headline reads in the user's language, as far as somebody knows it; said again whenever more is known. */
    public void language(UnaryOperator<String> shown) {
        language = shown;
        listeners.forEach(Runnable::run);
    }

    /** The headline as the user reads it. */
    public String words(NewsRanking.Ranked headline) {
        return language.apply(headline.headline());
    }

    private void lookIfDue() {
        synchronized (this) {
            if (asking || !online || followed.isEmpty()) return;
            Instant now = clock.instant();
            if (asked != null && Duration.between(asked, now).compareTo(every) < 0) return;
            asking = true;
            asked = now;
        }
        worker.execute(this::look);
    }

    private void look() {
        boolean read = false;
        try {
            Instant now = clock.instant();
            List<NewsEntry> entries = feed.since(now.minus(FRESH)).stream()
                    .filter(headline -> headline.time() != null && headline.headline() != null)
                    .map(headline -> new NewsEntry(headline, List.of(), List.of(), null, NewsExclusivity.COMDIRECT_ONLY, List.of(), "", null, null)).toList();
            Map<String, List<NewsRanking.Ranked>> found = new HashMap<>();
            for (WatchlistEntry entry : followed) {
                String id = entry.listing().instrumentId();
                if (found.containsKey(id)) continue;
                List<NewsRanking.Ranked> about = NewsRanking.of(entries, id, entry.instrumentName(), now).stream()
                        .filter(item -> item.weight() >= WORTH).toList();
                if (!about.isEmpty()) found.put(id, about);
            }
            known = Map.copyOf(found);
            read = true;
        } catch (RuntimeException unreadable) {
            // The headlines known so far stay; the next look tries again.
        } finally {
            synchronized (this) {
                asking = false;
            }
        }
        if (read) listeners.forEach(Runnable::run);
    }

    /** Whether the feed is being asked at the moment. */
    public synchronized boolean looking() {
        return asking;
    }

    /** The headlines of the last day about a value, the heaviest first. */
    public List<NewsRanking.Ranked> about(WatchlistEntry entry) {
        return known.getOrDefault(entry.listing().instrumentId(), List.of());
    }

    /** The newest one. */
    public Optional<NewsRanking.Ranked> latest(WatchlistEntry entry) {
        return about(entry).stream().max(java.util.Comparator.comparing(NewsRanking.Ranked::time));
    }

    @Override public List<WatchHint> hints(Watched value) {
        lookIfDue();
        if (index(value.entry())) return List.of();
        List<NewsRanking.Ranked> about = about(value.entry());
        if (about.isEmpty()) return List.of();
        // A heavy one keeps its place for a day; among light ones only the newest counts.
        NewsRanking.Ranked shown = about.getFirst().weight() >= HEAVY ? about.getFirst() : latest(value.entry()).orElseThrow();
        Duration age = Duration.between(shown.time(), value.now().toInstant());
        if (age.compareTo(FRESH) > 0) return List.of();
        boolean heavy = shown.weight() >= HEAVY;
        boolean now = age.compareTo(JUST_NOW) <= 0;
        int rank = now ? heavy ? WatchHint.TODAY + 5 : WatchHint.LOOK + 6 : heavy ? WatchHint.LOOK + 4 : WatchHint.SOON + 2;
        String text = what(shown.topic()) + " " + ago(shown.time(), value.now());
        String detail = words(shown) + (shown.source().isBlank() ? "" : " (" + shown.source() + ")");
        return List.of(new WatchHint(rank, WatchHint.Symbol.NEWS, text, detail, new WorkspaceCommand.OpenNewsArticle(shown.id())));
    }

    /**
     * An index has no results and makes no forecasts. The headlines that name it are about the whole market, and "Prognose"
     * beside it would say something that is not so.
     */
    private static boolean index(WatchlistEntry entry) {
        Listing listing = entry.listing();
        return new Instrument(listing.instrumentId(), entry.instrumentName(), listing.venue(), listing.currency(), entry.isin(), entry.wkn(),
                listing.priceFactor(), List.of(listing.exchangeId())).isIndex();
    }

    /** What has happened, in words that nobody takes for a date to come; only "Meldung" where the topic alone would be a riddle. */
    private static String what(NewsRanking.Topic topic) {
        return switch (topic) {
            case FORECAST -> "Neue Prognose";
            case RESULTS -> "Neue Zahlen";
            case APPROVAL -> "Neues zur Zulassung";
            case ADVICE -> "Analystenurteil";
            case PEOPLE -> "Führungswechsel";
            case ORDER -> "Neuer Auftrag";
            case INSOLVENCY, TAKEOVER, LEGAL, RECALL -> topic.label();
            case CAPITAL, JOBS, MOVE -> "Meldung";
            case null -> "Meldung";
        };
    }

    /** "vor 20 Min.", "vor 3 Std.", "gestern". */
    public static String ago(Instant time, ZonedDateTime now) {
        long minutes = Math.max(0, Duration.between(time, now.toInstant()).toMinutes());
        if (minutes < 1) return "gerade eben";
        if (minutes < 60) return "vor " + minutes + " Min.";
        long hours = Math.round(minutes / 60.0);
        if (hours < 12 || time.atZone(now.getZone()).toLocalDate().equals(now.toLocalDate())) return "vor " + hours + " Std.";
        return "gestern";
    }

    @Override public Subscription onChange(Runnable changed) {
        listeners.add(changed);
        return () -> listeners.remove(changed);
    }
}
