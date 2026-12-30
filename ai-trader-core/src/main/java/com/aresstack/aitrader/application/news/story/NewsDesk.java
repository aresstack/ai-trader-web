package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.NewsEntry;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * All news of the program in one place: the broker's headlines, the additional sources and the user's subscriptions,
 * put together into stories. It reads by itself, more often while a window shows the news, and also without a login,
 * because most sources need none. What was read stays, over a failing source and over the end of the program, so a
 * window opens with content and an old story can be found again.
 *
 * <p>Every answer is a finished picture ({@link Board}) that is told to {@link #onChange}; nobody waits for a source.
 * All work is done on one background thread, which is never interrupted: a broken off question can cost the
 * connection to the broker.
 */
public final class NewsDesk implements AutoCloseable {
    /** How long a report is kept. */
    public static final int KEPT_DAYS = 90;
    /** How far back the board reaches until a window asks for more. */
    static final int SHOWN_DAYS = 14;
    /** Stories of these days are put together again with every new report; older ones are finished. */
    private static final int LIVE_DAYS = 3;
    private static final Duration WATCHED = Duration.ofMinutes(3);
    private static final Duration UNWATCHED = Duration.ofMinutes(10);
    private static final Duration COMPANY_AGAIN = Duration.ofMinutes(10);
    private static final System.Logger LOG = System.getLogger(NewsDesk.class.getName());

    /**
     * One source as the user sees it.
     *
     * @param trouble why it delivered nothing the last time; empty when it did
     * @param asOf    when it last delivered; null when never
     * @param off     true when nobody asked it, e.g. because the user switched it off
     */
    public record Source(String name, int reports, String trouble, Instant asOf, boolean off) {
        /** Whether what is shown of it may be outdated. */
        public boolean failed() {
            return !off && !trouble.isEmpty();
        }
    }

    /**
     * What there is at one moment.
     *
     * @param stories newest first
     * @param reach   the day the stories go back to
     * @param readAt  when a source last delivered something; null as long as none did
     * @param sources every source with what it delivered, the broker first
     * @param own     ISINs of the user's shares, in the depot or on a watchlist
     * @param loading true until the first reading is over
     */
    public record Board(List<NewsStory> stories, LocalDate reach, Instant readAt, List<Source> sources, Set<String> own, boolean loading) {
        public Board {
            stories = List.copyOf(stories);
            sources = List.copyOf(sources);
            own = Set.copyOf(own);
        }

        /** The story one of whose reports has this id. */
        public Optional<NewsStory> story(String reportId) {
            for (NewsStory story : stories) if (story.id().equals(reportId)) return Optional.of(story);
            return stories.stream().filter(story -> story.holds(reportId)).findFirst();
        }
    }

    private final Supplier<LiveNews> broker;
    private final Supplier<CombinedNews> more;
    private final StoryMaker maker;
    private final HeadlineReader.Themes themes;
    private final NewsArchive archive;
    private final NewsLook look;
    private final Supplier<Map<String, StoryWeight.Stake>> stakes;
    private final Supplier<NewsInGerman> german;
    private final Clock clock;
    private final ZoneId zone;
    private final ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(task -> {
        Thread thread = new Thread(task, "news-desk");
        thread.setDaemon(true);
        return thread;
    });
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger watching = new AtomicInteger();
    private final AtomicBoolean reading = new AtomicBoolean();
    private final AtomicBoolean arranging = new AtomicBoolean();
    private final Map<String, Instant> companies = new HashMap<>();
    private volatile Function<NewsStory, Optional<Double>> moves = story -> Optional.empty();
    private volatile Board board;
    private volatile Instant attempted;
    private Subscription translations;

    // Only the worker touches these.
    private final Map<String, NewsReport> reports = new LinkedHashMap<>();
    private List<NewsHeadline> brokerHeadlines = List.of();
    private NewsSourceState brokerState = NewsSourceState.off("");
    private Instant brokerAt;
    private List<Source> sources = List.of();
    private Instant readAt;
    private LocalDate reach;
    private List<NewsStory> settled = List.of();
    private LocalDate settledUntil;
    private Map<String, StoryWeight.Stake> settledFor = Map.of();
    private boolean settledTouched;
    private boolean loading = true;

    /**
     * @param broker the broker's headlines; null inside while there is no broker
     * @param more   the additional sources; null inside while none are installed
     * @param isins  ISIN of the security behind an id a source tags; empty when there is none
     * @param stakes the user's shares by ISIN; asked again with every new picture
     */
    public NewsDesk(Supplier<LiveNews> broker, Supplier<CombinedNews> more, HeadlineReader reader, java.util.function.UnaryOperator<String> isins,
                    NewsArchive archive, NewsLook look, Supplier<Map<String, StoryWeight.Stake>> stakes, Supplier<NewsInGerman> german,
                    Clock clock, ZoneId zone) {
        this.broker = broker;
        this.more = more;
        this.maker = new StoryMaker(reader, isins);
        this.themes = reader.themes();
        this.archive = archive;
        this.look = look;
        this.stakes = stakes;
        this.german = german;
        this.clock = clock;
        this.zone = zone;
        this.reach = today().minusDays(SHOWN_DAYS - 1);
        this.board = new Board(List.of(), reach, null, List.of(), Set.of(), true);
    }

    /** Shows what was kept and begins to read. */
    public NewsDesk start() {
        run(this::remember);
        translations = german.get().onChange(this::arrangeSoon);
        worker.scheduleWithFixedDelay(this::readWhenDue, 0, 20, TimeUnit.SECONDS);
        return this;
    }

    public Board board() {
        return board;
    }

    public NewsLook look() {
        return look;
    }

    public ZoneId zone() {
        return zone;
    }

    public Clock clock() {
        return clock;
    }

    /** Every theme a story can be filtered by. */
    public HeadlineReader.Themes themes() {
        return themes;
    }

    /** What is known about the companies the stories name. */
    public Companies companies() {
        return maker.companies();
    }

    /** Told on the background thread whenever there is a new picture. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** While a window shows the news they are read more often; closing the answer ends that. */
    public Subscription watch() {
        watching.incrementAndGet();
        AtomicBoolean closed = new AtomicBoolean();
        return () -> {
            if (!closed.getAndSet(true)) watching.decrementAndGet();
        };
    }

    /** Reads every source now, e.g. after the login or because the user wants it. */
    public void read() {
        if (reading.getAndSet(true)) return;
        run(() -> {
            reading.set(false);
            readAll();
        });
    }

    /** Also reads what the additional sources say about one company; at most every few minutes. */
    public void about(Instrument instrument) {
        if (instrument == null || instrument.id() == null || instrument.id().isBlank()) return;
        run(() -> {
            Instant now = clock.instant();
            Instant asked = companies.get(instrument.id());
            if (asked != null && Duration.between(asked, now).compareTo(COMPANY_AGAIN) < 0) return;
            companies.put(instrument.id(), now);
            combine(instrument, now);
            arrange();
        });
    }

    /** Brings the stories of older days in as well, as far back as they are kept. */
    public void reachBack(LocalDate day) {
        run(() -> {
            LocalDate wanted = day.isBefore(today().minusDays(KEPT_DAYS - 1)) ? today().minusDays(KEPT_DAYS - 1) : day;
            if (!wanted.isBefore(reach)) return;
            for (LocalDate older = reach.minusDays(1); !older.isBefore(wanted); older = older.minusDays(1)) {
                for (NewsReport report : archive.read(older)) reports.merge(report.id(), report, NewsReport::and);
            }
            reach = wanted;
            settledTouched = true;
            arrange();
        });
    }

    /** Whoever knows how prices moved since a story says so here; it makes stories important. */
    public void moves(Function<NewsStory, Optional<Double>> known) {
        moves = known;
    }

    /** Puts the stories together again soon, e.g. because the user's shares, a translation or a price changed. */
    public void arrangeSoon() {
        if (arranging.getAndSet(true)) return;
        try {
            worker.schedule(guarded(() -> {
                arranging.set(false);
                arrange();
            }), 700, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ended) {
            // The program ends.
        }
    }

    private void remember() {
        LocalDate today = today();
        archive.forgetBefore(today.minusDays(KEPT_DAYS - 1));
        for (LocalDate day = today; !day.isBefore(reach); day = day.minusDays(1)) {
            for (NewsReport report : archive.read(day)) reports.merge(report.id(), report, NewsReport::and);
        }
        if (!reports.isEmpty()) arrange();
    }

    private void readWhenDue() {
        try {
            Instant last = attempted;
            Duration every = watching.get() > 0 ? WATCHED : UNWATCHED;
            if (last == null || Duration.between(last, clock.instant()).abs().compareTo(every) >= 0) readAll();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Nachrichten nicht gelesen", failure);
        }
    }

    private void readAll() {
        Instant now = clock.instant();
        attempted = now;
        LiveNews feed = broker.get();
        if (feed == null) brokerState = NewsSourceState.off("");
        else {
            try {
                brokerHeadlines = feed.load(null);
                brokerState = NewsSourceState.ok(now);
                brokerAt = now;
            } catch (RuntimeException unreachable) {
                brokerState = NewsSourceState.failed(reason(unreachable));
            }
        }
        combine(null, now);
        loading = false;
        arrange();
    }

    private void combine(Instrument instrument, Instant now) {
        List<NewsReport> read = new ArrayList<>();
        List<Source> states = new ArrayList<>();
        if (broker.get() != null) {
            states.add(new Source("comdirect", brokerHeadlines.size(), brokerState.ok() ? "" : brokerState.message().isBlank() ? "nicht angemeldet" : brokerState.message(),
                    brokerAt, false));
        }
        CombinedNews combined = more.get();
        boolean delivered = brokerState.ok() && brokerAt != null && brokerAt.equals(now);
        if (combined == null) {
            for (NewsHeadline headline : brokerHeadlines) read.add(NewsReport.of(headline, now));
        } else {
            try {
                // While the broker cannot be reached its last headlines stay; they are not old for that.
                CombinedNews.Result result = combined.combine(brokerHeadlines, brokerHeadlines.isEmpty() ? brokerState : NewsSourceState.ok(now), instrument);
                for (NewsEntry entry : result.entries()) read.addAll(NewsReport.of(entry, now));
                for (CombinedNews.SourceResult source : result.sources()) {
                    boolean fresh = source.state().ok();
                    delivered |= fresh && source.items() > 0;
                    states.add(new Source(source.label(), source.items(), fresh ? "" : source.state().message().isBlank() ? "nicht erreichbar" : source.state().message(),
                            source.state().asOf(), source.state().status() == NewsSourceState.Status.OFF));
                }
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Zusätzliche Nachrichtenquellen ausgefallen", failure);
                for (NewsHeadline headline : brokerHeadlines) read.add(NewsReport.of(headline, now));
            }
        }
        sources = states;
        if (delivered) readAt = now;
        take(read);
    }

    /** Takes over what is new or changed and keeps it. */
    private void take(Collection<NewsReport> read) {
        Map<LocalDate, List<NewsReport>> changed = new LinkedHashMap<>();
        for (NewsReport report : read) {
            NewsReport known = reports.get(report.id());
            NewsReport now = known == null ? report : known.and(report);
            LocalDate day = day(now);
            if (now.equals(known) || day.isBefore(today().minusDays(KEPT_DAYS - 1))) continue;
            if (!day.isBefore(reach)) {
                reports.put(now.id(), now);
                if (settledUntil != null && day.isBefore(settledUntil)) settledTouched = true;
            }
            changed.computeIfAbsent(day, key -> new ArrayList<>()).add(now);
        }
        changed.forEach((day, some) -> {
            try {
                archive.add(day, some);
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Nachrichten nicht gespeichert", failure);
            }
        });
    }

    private void arrange() {
        LocalDate live = today().minusDays(LIVE_DAYS - 1);
        Map<String, StoryWeight.Stake> own = stakes.get();
        NewsInGerman translator = german.get();
        Function<String, Optional<String>> translated = translator::headline;
        if (settledTouched || !live.equals(settledUntil) || !own.equals(settledFor)) {
            settled = maker.stories(reports.values().stream().filter(report -> day(report).isBefore(live)).toList(), translated, own, moves);
            settledUntil = live;
            settledFor = Map.copyOf(own);
            settledTouched = false;
        }
        List<NewsStory> stories = new ArrayList<>(maker.stories(reports.values().stream().filter(report -> !day(report).isBefore(live)).toList(), translated, own, moves));
        stories.addAll(settled);
        Board next = new Board(stories, reach, readAt, sources, own.keySet(), loading);
        if (next.equals(board)) return;
        board = next;
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Ein Fenster konnte die Nachrichten nicht zeigen", failure);
            }
        }
    }

    private LocalDate today() {
        return clock.instant().atZone(zone).toLocalDate();
    }

    private LocalDate day(NewsReport report) {
        return report.time().atZone(zone).toLocalDate();
    }

    private static String reason(RuntimeException failure) {
        String text = failure.getMessage();
        return text == null ? "" : text;
    }

    private void run(Runnable task) {
        try {
            worker.execute(guarded(task));
        } catch (RejectedExecutionException ended) {
            // The program ends.
        }
    }

    private static Runnable guarded(Runnable task) {
        return () -> {
            try {
                task.run();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Nachrichten nicht bearbeitet", failure);
            }
        };
    }

    /** Ends the reading; a question on its way is let go through. */
    @Override public void close() {
        if (translations != null) translations.close();
        worker.shutdown();
        listeners.clear();
    }
}
