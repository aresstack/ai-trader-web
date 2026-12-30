package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscription;
import com.aresstack.aitrader.application.subscriptions.NewsSubscriptions;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Isin;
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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * All news of the program in one place: the broker's headlines, the additional sources and the user's subscriptions,
 * put together into stories. It reads by itself, more often while a window shows the news, and also without a login,
 * because most sources need none. What was read stays, over a failing source and over the end of the program, so a
 * window opens with content and an old story can be found again.
 *
 * <p>The broker's general list reaches back about ten days. For the security a window is about the desk therefore also
 * asks the broker for that security alone and reads the broker's public pages ({@link PublicNews}), which list years.
 * Those pages also tell the categories of a headline. The same headline read at two places stays one report.
 *
 * <p>What a subscription brings is told at once ({@link NewsSubscriptions#onChange}) and is in the next picture without
 * another source being asked; what nobody else reported goes with the subscription when the user cancels it.
 *
 * <p>Every answer is a finished picture ({@link Board}) that is told to {@link #onChange}; nobody waits for a source.
 * All work is done on one background thread, which is never interrupted: a broken off question can cost the
 * connection to the broker. The public pages are read slowly, so they have a thread of their own.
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
    /** The first page of a security is read again after this time, and so often the lists of the site are looked after. */
    private static final Duration PAGE_AGAIN = Duration.ofMinutes(30), LISTS_AGAIN = Duration.ofMinutes(5);
    /** So many lists of the site are read in a row once every one was read; the others wait for the next time. */
    private static final int LISTS_AT_ONCE = 2;
    /** Two reports with the same title are the same report when they are no further apart than this. */
    private static final Duration SAME_REPORT = Duration.ofHours(2);
    /** So many headlines of a subscription are brought in however old they are; a rare topic has few in two weeks. */
    private static final int A_SCREENFUL = 40;
    /** What the public pages are called among the sources. */
    private static final String SITE = "comdirect-Nachrichtenseiten";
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
     * @param categories the categories of the broker's site that occur among the stories, by the alphabet
     * @param followed the subscriptions whose headlines are among the stories, each as {@code NewsSubscription.origin}
     *                writes it; one that was ordered a moment ago may still be missing
     * @param loading true until the first reading is over
     */
    public record Board(List<NewsStory> stories, LocalDate reach, Instant readAt, List<Source> sources, Set<String> own, List<String> categories,
                        Set<String> followed, boolean loading) {
        public Board {
            stories = List.copyOf(stories);
            sources = List.copyOf(sources);
            own = Set.copyOf(own);
            categories = List.copyOf(categories);
            followed = Set.copyOf(followed);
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
    private final ExecutorService pages = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "news-pages");
        thread.setDaemon(true);
        return thread;
    });
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicInteger watching = new AtomicInteger();
    private final AtomicBoolean reading = new AtomicBoolean();
    private final AtomicBoolean arranging = new AtomicBoolean();
    private final AtomicBoolean reachingBack = new AtomicBoolean();
    /** The securities whose next older page is on its way. */
    private final Set<String> goingBack = java.util.concurrent.ConcurrentHashMap.newKeySet();
    private final Map<String, Instant> companies = new HashMap<>();
    private volatile Function<NewsStory, Optional<Double>> moves = story -> Optional.empty();
    private volatile Board board;
    private volatile Instant attempted;
    private volatile PublicNews site = PublicNews.none();
    /** What came of the public pages the last time; null while nobody read them. */
    private volatile Source siteState;
    private volatile NewsSubscriptions orders;
    private final Runnable ordersChanged = this::followAgain;
    private final AtomicBoolean followingAgain = new AtomicBoolean();
    private Subscription translations;

    /** How far the pages of one security were read. */
    private record Progress(int next, boolean further, Instant at) {
    }

    // Only the thread of the public pages touches these.
    private final Map<String, Progress> progress = new HashMap<>();
    private final Set<String> fromSite = new HashSet<>();
    /** The lists that were read since the start of the program. */
    private final Set<String> listed = new HashSet<>();
    private Instant listsAt;

    // Only the worker touches these.
    private final Map<String, NewsReport> reports = new LinkedHashMap<>();
    private List<NewsHeadline> brokerHeadlines = List.of();
    private volatile NewsSourceState brokerState = NewsSourceState.off("");
    private Instant brokerAt;
    private List<Source> sources = List.of();
    private Instant readAt;
    private LocalDate reach;
    private List<NewsStory> settled = List.of();
    private LocalDate settledUntil;
    private Map<String, StoryWeight.Stake> settledFor = Map.of();
    private Set<String> settledWith = Set.of();
    private boolean settledTouched;
    /** The subscriptions whose headlines were taken over; null until the first reading. */
    private Set<String> followed;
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
        this.board = new Board(List.of(), reach, null, List.of(), Set.of(), List.of(), Set.of(), true);
    }

    /** The broker's public pages, read beside the feed; to be said before {@link #start}. */
    public NewsDesk with(PublicNews pages) {
        site = pages;
        return this;
    }

    /** The user's subscriptions, whose headlines come in with the additional sources; to be said before {@link #start}. */
    public NewsDesk with(NewsSubscriptions subscriptions) {
        orders = subscriptions;
        return this;
    }

    /** Shows what was kept and begins to read. */
    public NewsDesk start() {
        run(this::remember);
        translations = german.get().onChange(this::arrangeSoon);
        if (orders != null) orders.onChange(ordersChanged);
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

    /** Also reads what the additional sources, the broker and its public pages list about one security; at most every few minutes. */
    public void about(Instrument instrument) {
        if (instrument == null || instrument.id() == null || instrument.id().isBlank()) return;
        run(() -> {
            Instant now = clock.instant();
            Instant asked = companies.get(instrument.id());
            if (asked != null && Duration.between(asked, now).compareTo(COMPANY_AGAIN) < 0) return;
            companies.put(instrument.id(), now);
            combine(instrument, now);
            arrange();
            byBroker(instrument, now);
        });
        readFirstPage(instrument);
    }

    /**
     * Older news on this security, a step further with every call: the next page of the site, and where that has no more
     * or cannot be read, older days as they were kept.
     */
    public void olderAbout(Instrument instrument) {
        if (instrument == null) return;
        String isin = isin(instrument);
        PublicNews.Kind kind = kind(instrument);
        if (isin.isEmpty() || kind == null) {
            reachFurther();
            return;
        }
        if (!goingBack.add(isin)) return;
        onSite(() -> {
            boolean read = false;
            try {
                Progress known = progress.get(isin);
                if (known != null && known.further()) {
                    readPage(isin, kind, known.next());
                    read = true;
                }
            } finally {
                if (!read) reachFurther();
                goingBack.remove(isin);
            }
        });
    }

    /** Another step into the archive; asked again before it is done, it stays one step. */
    private void reachFurther() {
        if (reachingBack.getAndSet(true)) return;
        run(() -> {
            try {
                if (reachTo(reach.minusDays(SHOWN_DAYS))) arrange();
            } finally {
                reachingBack.set(false);
            }
        });
    }

    /** Brings the stories of older days in as well, as far back as they are kept. */
    public void reachBack(LocalDate day) {
        run(() -> {
            if (reachTo(day)) arrange();
        });
    }

    /** Brings in the days one screenful of a subscription's headlines goes back to, as far back as anything is kept. */
    public void reachBackFor(NewsSubscription subscription) {
        run(() -> {
            if (orders == null) return;
            Optional<Instant> time = orders.published(subscription.id(), A_SCREENFUL);
            if (time.isPresent() && reachTo(time.get().atZone(zone).toLocalDate())) arrange();
        });
    }

    private boolean reachTo(LocalDate day) {
        LocalDate wanted = day.isBefore(oldest()) ? oldest() : day;
        if (!wanted.isBefore(reach)) return false;
        for (LocalDate older = reach.minusDays(1); !older.isBefore(wanted); older = older.minusDays(1)) {
            for (NewsReport report : archive.read(older)) reports.merge(report.id(), report, NewsReport::and);
        }
        reach = wanted;
        settledTouched = true;
        fold();
        return true;
    }

    private LocalDate oldest() {
        return today().minusDays(KEPT_DAYS - 1);
    }

    /** The broker's own list for this security, which holds its headlines from before the general list begins. */
    private void byBroker(Instrument instrument, Instant now) {
        LiveNews feed = broker.get();
        if (feed == null || !brokerState.ok()) return;
        try {
            List<NewsHeadline> own = feed.about(instrument.id());
            if (own.isEmpty()) return;
            takeAll(own.stream().map(headline -> NewsReport.of(headline, now)).toList());
            arrange();
        } catch (RuntimeException unanswered) {
            LOG.log(System.Logger.Level.DEBUG, "Der Broker nennt keine Meldungen zu einem einzelnen Wert", unanswered);
        }
    }

    /** Takes reports on one security, bringing in the days they go back to. */
    private void takeAll(List<NewsReport> found) {
        found.stream().map(this::day).filter(day -> !day.isBefore(oldest())).min(LocalDate::compareTo).ifPresent(this::reachTo);
        take(found);
        fold();
    }

    // --- The broker's public pages -------------------------------------------------------------------

    /** The newest headlines on a security; they are not read again while they are fresh. */
    private void readFirstPage(Instrument instrument) {
        String isin = isin(instrument);
        PublicNews.Kind kind = kind(instrument);
        if (isin.isEmpty() || kind == null) return;
        onSite(() -> {
            Progress known = progress.get(isin);
            if (known == null || Duration.between(known.at(), clock.instant()).compareTo(PAGE_AGAIN) >= 0) readPage(isin, kind, 0);
        });
    }

    private void readPage(String isin, PublicNews.Kind kind, int page) {
        Instant now = clock.instant();
        Progress known = progress.get(isin);
        PublicNews.Page answer = site.about(isin, kind, page);
        // What is older than the archive keeps would only be thrown away.
        boolean kept = answer.headlines().isEmpty() || !answer.headlines().getLast().time().atZone(zone).toLocalDate().isBefore(oldest());
        progress.put(isin, page == 0 && known != null ? new Progress(known.next(), known.further(), now)
                : new Progress(page + 1, answer.further() && kept, known == null ? now : known.at()));
        read(answer.headlines(), headline -> NewsReport.of(headline, isin, "", now), true, now);
    }

    private String isin(Instrument instrument) {
        return Isin.valid(instrument.isin()) ? instrument.isin() : maker.isin(instrument.id());
    }

    /** Null for what the site keeps no news of, e.g. a bond or a warrant. */
    private static PublicNews.Kind kind(Instrument instrument) {
        if (instrument.isIndex()) return PublicNews.Kind.INDEX;
        return switch (instrument.type().strip().toLowerCase(Locale.ROOT)) {
            case "", "aktie" -> PublicNews.Kind.SHARE;
            case "etf", "etc", "etn", "fonds" -> PublicNews.Kind.FUND;
            default -> null;
        };
    }

    /** Looks after the lists of the site: its categories, and everything while the broker's feed is not there. */
    private void readLists() {
        Instant now = clock.instant();
        if (listsAt != null && Duration.between(listsAt, now).abs().compareTo(LISTS_AGAIN) < 0) return;
        listsAt = now;
        readList(LISTS_AT_ONCE);
    }

    /**
     * Reads the list that is due next and then, as a task of its own, the one after it: a security the user opens
     * meanwhile does not wait for all of them. What was not read since the start of the program does not count, so the
     * news of the night have their categories soon after the start.
     */
    private void readList(int most) {
        Instant now = clock.instant();
        Optional<PublicNews.Listing> list = site.next(!brokerState.ok());
        if (list.isEmpty()) return;
        read(list.get().headlines(), headline -> NewsReport.of(headline, "", list.get().category(), now), false, now);
        int left = listed.add(list.get().category()) ? most : most - 1;
        if (left > 0) onSite(() -> readList(left));
    }

    /** Reads the public pages that are due now and waits for them, for whoever checks this source; never call it on the screen's thread. */
    public void readSite() {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        onSite(() -> {
            try {
                listsAt = null;
                readLists();
            } finally {
                done.countDown();
            }
        });
        try {
            done.await(1, TimeUnit.MINUTES);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    private void onSite(Runnable task) {
        try {
            pages.execute(guarded(() -> {
                try {
                    task.run();
                } catch (RuntimeException unreadable) {
                    Source before = siteState;
                    siteState = new Source(SITE, fromSite.size(), reason(unreadable).isBlank() ? "nicht erreichbar" : reason(unreadable), before == null ? null : before.asOf(), false);
                    arrangeSoon();
                }
            }));
        } catch (RejectedExecutionException ended) {
            // The program ends.
        }
    }

    /** @param bringsDays whether the days these headlines go back to are to be shown; a list of everything does not ask for that */
    private void read(List<PublicNews.Headline> headlines, Function<PublicNews.Headline, NewsReport> report, boolean bringsDays, Instant now) {
        headlines.forEach(headline -> fromSite.add(headline.id()));
        siteState = new Source(SITE, fromSite.size(), "", now, false);
        List<NewsReport> found = headlines.stream().filter(headline -> !headline.time().isAfter(now.plus(SAME_REPORT))).map(report).toList();
        run(() -> {
            if (bringsDays) found.stream().map(this::day).filter(day -> !day.isBefore(oldest())).min(LocalDate::compareTo).ifPresent(this::reachTo);
            Map<String, List<NewsReport>> known = byTitle();
            List<NewsReport> read = new ArrayList<>();
            for (NewsReport page : found) {
                if (day(page).isBefore(reach)) continue;
                read.add(twin(page, known).map(twin -> twin.also(page)).orElse(page));
            }
            if (!read.isEmpty()) readAt = now;
            take(read);
            arrange();
        });
    }

    /** The reports other sources than the public pages brought, by their title. */
    private Map<String, List<NewsReport>> byTitle() {
        Map<String, List<NewsReport>> titles = new HashMap<>();
        for (NewsReport report : reports.values()) if (!report.fromPages()) titles.computeIfAbsent(plain(report), key -> new ArrayList<>(1)).add(report);
        return titles;
    }

    private static String plain(NewsReport report) {
        return HeadlineReader.plain(report.title()).toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{Nd}]+", "");
    }

    /** The same report from a source that says more about it than a page does. */
    private static Optional<NewsReport> twin(NewsReport page, Map<String, List<NewsReport>> known) {
        return known.getOrDefault(plain(page), List.of()).stream().filter(other -> apart(page, other).compareTo(SAME_REPORT) <= 0)
                .min(java.util.Comparator.comparing(other -> apart(page, other)));
    }

    private static Duration apart(NewsReport one, NewsReport other) {
        return Duration.between(one.time(), other.time()).abs();
    }

    /** A headline first read on a page may arrive from the feed later; from then on it is that report. */
    private void fold() {
        List<NewsReport> alone = reports.values().stream().filter(NewsReport::fromPages).toList();
        if (alone.isEmpty()) return;
        Map<String, List<NewsReport>> known = byTitle();
        for (NewsReport page : alone) {
            twin(page, known).ifPresent(twin -> {
                reports.remove(page.id());
                // Another page may have added to it a moment ago.
                reports.put(twin.id(), reports.get(twin.id()).also(page));
                if (settledUntil != null && day(twin).isBefore(settledUntil)) settledTouched = true;
            });
        }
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
        archive.forgetBefore(oldest());
        for (LocalDate day = today; !day.isBefore(reach); day = day.minusDays(1)) {
            for (NewsReport report : archive.read(day)) reports.merge(report.id(), report, NewsReport::and);
        }
        fold();
        if (!reports.isEmpty()) arrange();
    }

    private void readWhenDue() {
        try {
            Instant last = attempted;
            Duration every = watching.get() > 0 ? WATCHED : UNWATCHED;
            if (last == null || Duration.between(last, clock.instant()).abs().compareTo(every) >= 0) readAll();
            onSite(this::readLists);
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
        // Whoever read the sources before this desk may have done so before the last subscription was ordered.
        CombinedNews combined = more.get();
        Set<String> running = running();
        if (followed == null && combined != null) combined.readAgain(NewsSubscriptions.PROVIDER);
        combine(null, now);
        if (followed == null && combined != null) followed = running;
        loading = false;
        arrange();
    }

    /** A subscription was ordered, cancelled or read: its headlines are taken over now, and no other source is asked for that. */
    private void followAgain() {
        if (followingAgain.getAndSet(true)) return;
        run(() -> {
            followingAgain.set(false);
            if (more.get() == null) return;
            Set<String> running = running();
            combine(clock.instant(), (combined, state) -> combined.combineAgain(NewsSubscriptions.PROVIDER, brokerHeadlines, state));
            followed = running;
            arrange();
        });
    }

    private Set<String> running() {
        return orders == null ? Set.of() : orders.origins();
    }

    private void combine(Instrument instrument, Instant now) {
        combine(now, (combined, state) -> combined.combine(brokerHeadlines, state, instrument));
    }

    private void combine(Instant now, BiFunction<CombinedNews, NewsSourceState, CombinedNews.Result> together) {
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
                CombinedNews.Result result = together.apply(combined, brokerHeadlines.isEmpty() ? brokerState : NewsSourceState.ok(now));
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
        fold();
    }

    /** Takes over what is new or changed and keeps it. */
    private void take(Collection<NewsReport> read) {
        Map<LocalDate, List<NewsReport>> changed = new LinkedHashMap<>();
        for (NewsReport report : read) {
            NewsReport known = reports.get(report.id());
            NewsReport now = known == null ? report : known.and(report);
            LocalDate day = day(now);
            if (now.equals(known) || day.isBefore(oldest())) continue;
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
        Set<String> running = running();
        List<NewsReport> wanted = reports.values().stream().filter(report -> orders == null || !report.cancelled(running)).toList();
        if (settledTouched || !live.equals(settledUntil) || !own.equals(settledFor) || !running.equals(settledWith)) {
            settled = maker.stories(wanted.stream().filter(report -> day(report).isBefore(live)).toList(), translated, own, moves);
            settledUntil = live;
            settledFor = Map.copyOf(own);
            settledWith = running;
            settledTouched = false;
        }
        List<NewsStory> stories = new ArrayList<>(maker.stories(wanted.stream().filter(report -> !day(report).isBefore(live)).toList(), translated, own, moves));
        stories.addAll(settled);
        List<Source> all = new ArrayList<>(sources);
        if (siteState != null) all.add(siteState);
        List<String> categories = stories.stream().flatMap(story -> story.categories().stream()).distinct().sorted(java.text.Collator.getInstance(Locale.GERMAN)::compare).toList();
        Set<String> following = new HashSet<>(running);
        following.retainAll(followed == null ? Set.of() : followed);
        Board next = new Board(stories, reach, readAt, all, own.keySet(), categories, following, loading);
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
        if (orders != null) orders.removeListener(ordersChanged);
        pages.shutdown();
        worker.shutdown();
        listeners.clear();
    }
}
