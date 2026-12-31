package com.aresstack.aitrader.application.watchlist;

import com.aresstack.aitrader.application.briefing.NewsRanking;
import com.aresstack.aitrader.application.news.SecurityNews;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.workspace.WorkspaceCommand;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.WatchlistEntry;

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
 * News about watched values, for a warrant those about its underlying. They are the ones the news window shows: whenever the
 * program has read something new it is looked through for every value at once, and no source is asked for one on its own,
 * whatever the length of the list. Headlines that say nothing (lists of "stocks to watch", chart commentary, advertising) are
 * left out.
 */
public final class WatchNews implements WatchHints.Source {
    /** How long a headline is worth a hint. */
    private static final Duration FRESH = Duration.ofHours(24);
    private static final Duration JUST_NOW = Duration.ofMinutes(60);
    /** Headlines below this weight mention the company without a word about it. */
    private static final int WORTH = 3;
    /** Results, forecasts, takeovers and the like, or a report many publishers carried. */
    private static final int HEAVY = 6;

    private final SecurityNews news;
    private final UnaryOperator<Instrument> subject;
    private final Clock clock;
    private final Executor worker;
    private final Duration every;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private volatile Map<String, List<NewsRanking.Ranked>> known = Map.of();
    private volatile List<WatchlistEntry> followed = List.of();
    private volatile UnaryOperator<String> language = UnaryOperator.identity();
    /** Whether there is something that was not looked through yet, and when that was done last. */
    private boolean behind = true;
    private Instant looked;
    private boolean looking;
    /** Open while somebody watches. */
    private Subscription watching;

    /**
     * @param subject the security whose news count: the underlying of a product, else the very one; never waits
     * @param every   the news are looked through at most so often, however often something new comes in
     */
    public WatchNews(SecurityNews news, UnaryOperator<Instrument> subject, Clock clock, Executor worker, Duration every) {
        this.news = news;
        this.subject = subject;
        this.clock = clock;
        this.worker = worker;
        this.every = every;
        news.onChange(this::again);
    }

    @Override public void follow(List<WatchlistEntry> entries) {
        boolean more = !followed.containsAll(entries);
        followed = entries;
        synchronized (this) {
            if (more) looked = null;
            if (entries.isEmpty() && watching != null) {
                watching.close();
                watching = null;
            } else if (!entries.isEmpty() && watching == null) {
                watching = news.watch();
            }
        }
        lookIfDue();
    }

    /** Something else may be known than before: a report came in, or somebody found out what a warrant is on. */
    public void again() {
        synchronized (this) {
            behind = true;
        }
        lookIfDue();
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
            if (looking || followed.isEmpty()) return;
            Instant now = clock.instant();
            if (looked != null && (!behind || Duration.between(looked, now).compareTo(every) < 0)) return;
            looking = true;
            behind = false;
            looked = now;
        }
        worker.execute(this::look);
    }

    private void look() {
        boolean read = false;
        try {
            Instant now = clock.instant();
            Map<String, List<NewsRanking.Ranked>> found = new HashMap<>();
            for (WatchlistEntry entry : followed) {
                String id = entry.listing().instrumentId();
                if (found.containsKey(id)) continue;
                Instrument about = subject.apply(instrument(entry));
                List<NewsRanking.Ranked> theirs = NewsRanking.of(news.known(about, now.minus(FRESH)), about.id(), about.name(), now).stream()
                        .filter(item -> item.weight() >= WORTH).toList();
                if (!theirs.isEmpty()) found.put(id, theirs);
            }
            known = Map.copyOf(found);
            read = true;
        } catch (RuntimeException unreadable) {
            // The headlines known so far stay; the next look tries again.
            synchronized (this) {
                behind = true;
            }
        } finally {
            synchronized (this) {
                looking = false;
            }
        }
        if (read) listeners.forEach(Runnable::run);
    }

    /** Whether the news are being looked through at the moment. */
    public synchronized boolean looking() {
        return looking;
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
        // An index has no results and makes no forecasts. The headlines that name it are about the whole market, and "Prognose"
        // beside it would say something that is not so.
        if (subject.apply(instrument(value.entry())).isIndex()) return List.of();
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

    private static Instrument instrument(WatchlistEntry entry) {
        Listing listing = entry.listing();
        return new Instrument(listing.instrumentId(), entry.instrumentName(), listing.venue(), listing.currency(), entry.isin(), entry.wkn(),
                listing.priceFactor(), List.of(listing.exchangeId()));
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
