package com.aresstack.aitrader.application.news.story;

import com.aresstack.aitrader.application.LiveNews;
import com.aresstack.aitrader.application.impact.Companies;
import com.aresstack.aitrader.application.impact.Company;
import com.aresstack.aitrader.application.news.CombinedNews;
import com.aresstack.aitrader.application.news.ExternalNewsPort;
import com.aresstack.aitrader.application.news.NewsInGerman;
import com.aresstack.aitrader.application.news.NewsMerger;
import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.PublicNews;
import com.aresstack.aitrader.application.news.SecurityNews.Effort;
import com.aresstack.aitrader.application.news.story.StoryFilter.Focus;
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
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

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
 * <p>Three months of news are tens of thousands of reports, and every window goes through the picture again with every
 * change. So it holds everything of the last two weeks only, and from the days before what somebody asks for: the news
 * of one security ({@link #reachBack(Focus, LocalDate)}) or of one subscription ({@link #reachBackFor}). Whoever pages on
 * gets whole days ({@link #reachBack(LocalDate)}), and a search goes through all days without bringing them in
 * ({@link #search}).
 *
 * <p>Every answer is a finished picture ({@link Board}) that is told to {@link #onChange}; nobody waits for a source.
 * Whoever wants to know something reads that picture, or the days before it with {@link #past}: a question never asks a
 * source again, so what was read stays there to be read while a source refuses to answer. Sources are asked by the desk
 * alone: on its own time, because somebody wants it ({@link #read}), and about one security ({@link #about}), however many
 * windows, advisors and other parts of the program ask for it.
 *
 * <p>The picture is made on one background thread that never waits for a source, so nobody waits for the news of today
 * because a source takes its time over the news of one company. The sources are asked beside it: the general lists, the
 * public pages and the questions about single securities ({@link Inquiries}) each on threads of their own. None of them is
 * ever interrupted: a broken off question can cost the connection to the broker.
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
    /** So many securities are asked about again once the broker is there. */
    private static final int UNASKED = 12;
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
     * @param reach   the day the stories go back to; what is older is only about a security or a topic somebody asked for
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

        /** The stories of the days that are here in full. */
        public List<NewsStory> recent(ZoneId zone) {
            Instant start = reach.atStartOfDay(zone).toInstant();
            return stories.stream().filter(story -> !story.reports().getLast().time().isBefore(start)).toList();
        }

        /** These stories and those found in older days, each once: some of those may be here as well, because somebody asked for the news of one security. */
        public List<NewsStory> and(List<NewsStory> older) {
            if (older.isEmpty()) return stories;
            Set<String> known = new HashSet<>();
            older.forEach(story -> story.reports().forEach(report -> known.add(report.id())));
            return Stream.concat(stories.stream().filter(story -> story.reports().stream().noneMatch(report -> known.contains(report.id()))), older.stream()).toList();
        }

        /** The story one of whose reports has this id. */
        public Optional<NewsStory> story(String reportId) {
            for (NewsStory story : stories) if (story.id().equals(reportId)) return Optional.of(story);
            return stories.stream().filter(story -> story.holds(reportId)).findFirst();
        }
    }

    /**
     * What a search found in the days before the board begins.
     *
     * @param stories newest first
     * @param until   the first day that was not looked through any more, because the board has it
     * @param first   the oldest day with news that was looked through so far; null while there was none
     * @param done    whether that is all
     */
    public record Found(List<NewsStory> stories, LocalDate until, LocalDate first, boolean done) {
        public Found {
            stories = List.copyOf(stories);
        }
    }

    /** What was brought in of older days beside what the board holds in full: how far back, and what belongs to it. */
    private record Further(LocalDate back, Predicate<NewsReport> wanted) {
    }

    /** The broker's list as it was read last, when that was, and whether it could be read just now. */
    private record Feed(List<NewsHeadline> headlines, NewsSourceState state, Instant at) {
        /** While the broker cannot be reached its last headlines stay; they are not old for that. */
        private NewsSourceState standing(Instant now) {
            return headlines.isEmpty() ? state : NewsSourceState.ok(now);
        }

        private Source source() {
            return new Source(NewsMerger.COMDIRECT, headlines.size(), state.ok() ? "" : state.message().isBlank() ? "nicht angemeldet" : state.message(), at, false);
        }
    }

    /**
     * What sources said, before it is on the board.
     *
     * @param sources every source with what it delivered; empty when none could be asked
     * @param newest  when the newest of it was read; null when nothing was delivered
     * @param silent  why sources had no answer to a question about one security
     */
    private record Answer(List<NewsReport> reports, List<Source> sources, Instant newest, List<String> silent) {
    }

    /** One look at every source. */
    private static final class Reading {
        private final CompletableFuture<Void> over = new CompletableFuture<>();
        /** When it began; null while it waits for the one before. */
        private volatile Instant at;
    }

    private final Supplier<LiveNews> broker;
    private final Supplier<CombinedNews> more;
    private final StoryMaker maker;
    /** The stories of a search are made beside those of the board. */
    private final StoryMaker finder;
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
    /** Where every source is asked for its general news, where the public pages are read, and where the disk is looked through. */
    private final ExecutorService general = queue("news-reading"), pages = queue("news-pages"), searches = queue("news-search");
    private final Inquiries inquiries;
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final CompletableFuture<Void> begun = new CompletableFuture<>();
    private final AtomicInteger watching = new AtomicInteger();
    private final AtomicBoolean arranging = new AtomicBoolean();
    /** The securities whose next older page is on its way. */
    private final Set<String> goingBack = ConcurrentHashMap.newKeySet();
    private volatile Function<NewsStory, Optional<Double>> moves = story -> Optional.empty();
    private volatile Function<String, Optional<String>> names = isin -> Optional.empty();
    /** The user's shares as of the last picture. */
    private volatile Map<String, StoryWeight.Stake> own = Map.of();
    private volatile Board board;
    private volatile Feed feed = new Feed(List.of(), NewsSourceState.off(""), null);
    /** The last look at every source, or the next one while it waits. Only with the lock of {@link #general}. */
    private Reading reading;
    /** The last securities the broker could not be asked about, because he was not there. */
    private final Map<String, Instrument> unasked = new LinkedHashMap<>() {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Instrument> eldest) {
            return size() > UNASKED;
        }
    };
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
    private List<Source> sources = List.of();
    private Instant readAt;
    private LocalDate reach;
    /** By the security or the origin of the subscription. */
    private final Map<Object, Further> further = new HashMap<>();
    private List<NewsStory> settled = List.of();
    private LocalDate settledUntil;
    private Map<String, StoryWeight.Stake> settledFor = Map.of();
    private Set<String> settledWith = Set.of();
    private boolean settledTouched;
    /** The subscriptions whose headlines were taken over; null until the first reading. */
    private volatile Set<String> followed;
    private boolean loading = true;
    /** Told once the board has what came in meanwhile. */
    private final List<Runnable> waiting = new ArrayList<>();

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
        this.finder = new StoryMaker(reader, isins);
        this.themes = reader.themes();
        this.archive = archive;
        this.look = look;
        this.stakes = stakes;
        this.german = german;
        this.clock = clock;
        this.zone = zone;
        this.reach = today().minusDays(SHOWN_DAYS - 1);
        this.board = new Board(List.of(), reach, null, List.of(), Set.of(), List.of(), Set.of(), true);
        this.inquiries = new Inquiries(clock, Map.of(Inquiries.Part.BROKER, this::askBroker, Inquiries.Part.FREE, errand -> ask(errand, source -> !source.scarce()),
                Inquiries.Part.SCARCE, errand -> ask(errand, ExternalNewsPort::scarce), Inquiries.Part.PAGES, this::readFirstPage), pages);
    }

    /** A thread that works through what it is given and goes when there is nothing to do; it is never interrupted. */
    static ExecutorService queue(String name) {
        ThreadPoolExecutor queue = new ThreadPoolExecutor(1, 1, 30, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), task -> {
            Thread thread = new Thread(task, name);
            thread.setDaemon(true);
            thread.setPriority(Thread.NORM_PRIORITY - 1);
            return thread;
        });
        queue.allowCoreThreadTimeOut(true);
        return queue;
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

    /** What the user calls a security, by its ISIN, so that its news are found by that name; to be said before {@link #start}. */
    public NewsDesk with(Function<String, Optional<String>> calledSo) {
        names = calledSo;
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

    /**
     * The same for a caller that may wait, e.g. an advisor's tool: right after the start there is something on it, or the
     * first reading is over, or the patience is. Never call it on the interface thread.
     */
    public Board board(Duration patience) {
        CountDownLatch there = new CountDownLatch(1);
        Runnable look = () -> {
            if (!board.loading() || !board.stories().isEmpty()) there.countDown();
        };
        try (Subscription changes = onChange(look)) {
            look.run();
            there.await(patience.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        return board;
    }

    /** Done once every source was asked for the first time since the start; until then the board may only hold what was kept. */
    public CompletableFuture<Void> firstReading() {
        return begun.copy();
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

    /** What a story can be found by. */
    public StoryText text() {
        return new StoryText(german.get(), maker.companies(), names);
    }

    /** The headline of a story in the language the user reads: a foreign one in German where there is a German version. */
    public String headline(NewsStory story) {
        return german.get().headline(story.lead().title()).map(HeadlineReader::plain).filter(title -> !title.isBlank()).orElse(story.title());
    }

    /** What is known about the companies the stories name. */
    public Companies companies() {
        return maker.companies();
    }

    /** ISINs of the companies a report may be about: those its headline names and those a source relates it to. */
    Set<String> isins(NewsReport report) {
        return maker.companies(report);
    }

    /** What the user calls the security with this ISIN; empty when nobody has a name for it. */
    public Optional<String> name(String isin) {
        return names.apply(isin).or(() -> maker.companies().find(isin).map(Company::name)).filter(name -> !name.isBlank());
    }

    /** What a source is called, by the id a report was carried under. */
    public String sourceName(String provider) {
        if (provider.equals(PublicNews.PROVIDER)) return NewsMerger.COMDIRECT;
        CombinedNews combined = more.get();
        return combined == null ? provider : combined.labelOf(provider);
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
        read(Duration.ZERO);
    }

    /**
     * The same for somebody who is content with what the desk read a while ago. However many ask, one look serves them all;
     * the broker's headlines are on the board first, because some of the others take their time.
     *
     * @param enough how long ago the last look may have begun
     * @return done once the board has what came of it, at once when nothing has to be read
     */
    public CompletableFuture<Void> read(Duration enough) {
        Reading next;
        synchronized (general) {
            if (reading != null && (reading.at == null || Duration.between(reading.at, clock.instant()).abs().compareTo(enough) < 0)) return reading.over.copy();
            reading = next = new Reading();
        }
        on(general, () -> {
            next.at = clock.instant();
            readAll(next.at);
            // What was read is taken over by the worker; whatever it is given after that comes later.
        }).thenCompose(read -> run(() -> { })).thenRun(() -> next.over.complete(null));
        return next.over.copy();
    }

    /**
     * Also reads what the additional sources, the broker and its public pages list about one security; at most every few
     * minutes, however many ask for it.
     *
     * @return done once the board has it, at once when nothing has to be read; nobody has to wait for it
     */
    public CompletableFuture<Void> about(Instrument instrument) {
        return about(instrument, Effort.FULL);
    }

    /** The same for one of many securities, of which not every source may be asked, see {@link Effort}. */
    public CompletableFuture<Void> about(Instrument instrument, Effort effort) {
        if (instrument == null || instrument.id() == null || instrument.id().isBlank()) return CompletableFuture.completedFuture(null);
        return inquiries.about(instrument, effort, COMPANY_AGAIN);
    }

    /** When the desk last looked after this security alone; empty when it never did. */
    public Optional<Instant> lookedAfter(Instrument instrument) {
        return instrument == null || instrument.id() == null ? Optional.empty() : inquiries.at(instrument.id());
    }

    /** Why sources had no answer the last time they were asked about this security, each with its name. */
    List<String> silent(Instrument instrument, Effort effort) {
        return inquiries.silent(instrument.id(), effort);
    }

    /** Older news on this security, a step further with every call, see {@link #olderAbout(Instrument, Focus)}. */
    public void olderAbout(Instrument instrument) {
        if (instrument != null) olderAbout(instrument, focus(instrument));
    }

    /**
     * Older news on this security, a step further with every call: first everything that was kept about it, then one more
     * page of the site.
     *
     * @param about what its news are; for an index that takes more than its id
     */
    public void olderAbout(Instrument instrument, Focus about) {
        run(() -> {
            if (bringIn(about, oldest())) arrange();
            else readNextPage(instrument);
        });
    }

    private void readNextPage(Instrument instrument) {
        String isin = isin(instrument);
        PublicNews.Kind kind = kind(instrument);
        if (isin.isEmpty() || kind == null || !goingBack.add(isin)) return;
        onSite(() -> {
            try {
                Progress known = progress.get(isin);
                if (known != null && known.further()) readPage(isin, kind, known.next());
            } finally {
                goingBack.remove(isin);
            }
        });
    }

    /** Brings the stories of older days in as well, as far back as they are kept. */
    public void reachBack(LocalDate day) {
        run(() -> {
            if (reachTo(day)) arrange();
        });
    }

    /**
     * Brings in what older days hold on one security, as far back as they are kept; what else happened then stays put away.
     *
     * @return done once the board has it
     */
    public CompletableFuture<Void> reachBack(Focus about, LocalDate day) {
        return run(() -> {
            if (bringIn(about, day)) arrange();
        });
    }

    /** Brings in every headline of a subscription that is kept. */
    public void reachBackFor(NewsSubscription subscription) {
        String origin = subscription.origin();
        run(() -> {
            if (bringIn(origin, oldest(), report -> report.orders().contains(origin))) arrange();
        });
    }

    /**
     * Looks for words in the days before the board begins, beginning with the newest of them. The answers come on a
     * background thread, the first ones while older days are still being looked through.
     *
     * @param words as the user typed them, see {@link StoryText}
     * @param from  the first day that counts; null for as far back as anything is kept
     * @return closing it ends the search
     */
    public Subscription search(String words, LocalDate from, Consumer<Found> told) {
        AtomicBoolean ended = new AtomicBoolean();
        LocalDate until = board.reach(), first = from == null || from.isBefore(oldest()) ? oldest() : from;
        try {
            searches.execute(() -> {
                try {
                    new ArchiveSearch(archive, finder, text()).run(words, until, first, reports -> finder.stories(valid(reports), german.get()::headline, own, moves),
                            ended::get, told);
                } catch (RuntimeException failure) {
                    LOG.log(System.Logger.Level.WARNING, "Gespeicherte Nachrichten nicht durchsucht", failure);
                    if (!ended.get()) told.accept(new Found(List.of(), until, null, true));
                }
            });
        } catch (RejectedExecutionException closed) {
            // The program ends.
        }
        return () -> ended.set(true);
    }

    /**
     * What is kept of the days before the board begins, for somebody who asks once: it is read from the disk and not
     * brought in, and no source is asked.
     *
     * @param about the security whose news count; {@link Focus#none()} for all
     * @param words as in {@link #search}; empty for whatever was written
     * @param from  the first day that counts; null for as far back as anything is kept
     * @param to    the last day that counts; null for all of them until the board begins
     */
    public CompletableFuture<Found> past(Focus about, String words, LocalDate from, LocalDate to) {
        LocalDate until = before(to), first = from == null || from.isBefore(oldest()) ? oldest() : from;
        return kept(() -> new ArchiveSearch(archive, finder, text()).all(about, words, until, first,
                reports -> finder.stories(valid(reports), german.get()::headline, own, moves)), new Found(List.of(), until, null, true));
    }

    /**
     * The single reports that are kept of the days before the board begins, for somebody who does not go by stories but
     * e.g. by country. Making stories of whole weeks takes long, reading them does not.
     *
     * @param from the first day that counts
     * @param to   the last day that counts; null for all of them until the board begins
     */
    public CompletableFuture<List<NewsReport>> past(LocalDate from, LocalDate to) {
        LocalDate until = before(to), first = from.isBefore(oldest()) ? oldest() : from;
        return kept(() -> {
            List<NewsReport> all = new ArrayList<>();
            for (LocalDate day = until.minusDays(1); !day.isBefore(first); day = day.minusDays(1)) all.addAll(archive.read(day));
            return List.copyOf(valid(all));
        }, List.of());
    }

    /** The first day a look at older days does not read any more. */
    private LocalDate before(LocalDate last) {
        LocalDate reach = board.reach();
        return last != null && last.isBefore(reach) ? last.plusDays(1) : reach;
    }

    /** Reads what is on the disk beside the board, one question after the other. */
    private <T> CompletableFuture<T> kept(Supplier<T> look, T nothing) {
        CompletableFuture<T> told = new CompletableFuture<>();
        try {
            searches.execute(() -> {
                T found = nothing;
                try {
                    found = look.get();
                } catch (RuntimeException failure) {
                    LOG.log(System.Logger.Level.WARNING, "Gespeicherte Nachrichten nicht gelesen", failure);
                } finally {
                    told.complete(found);
                }
            });
        } catch (RejectedExecutionException closed) {
            told.complete(nothing);
        }
        return told;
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

    /** @return whether there was anything */
    private boolean bringIn(Focus about, LocalDate day) {
        Focus security = about.security();
        return security.set() && bringIn(security, day, report -> security.mayHold(report, maker.companies(report)));
    }

    private boolean bringIn(Object what, LocalDate day, Predicate<NewsReport> wanted) {
        LocalDate back = day.isBefore(oldest()) ? oldest() : day;
        Further known = further.get(what);
        LocalDate from = known != null && known.back().isBefore(reach) ? known.back() : reach;
        if (!back.isBefore(from)) return false;
        further.put(what, new Further(back, wanted));
        boolean found = false;
        for (LocalDate older = from.minusDays(1); !older.isBefore(back); older = older.minusDays(1)) {
            for (NewsReport report : archive.read(older)) {
                if (!wanted.test(report)) continue;
                NewsReport before = reports.get(report.id());
                NewsReport now = before == null ? report : before.and(report);
                if (now.equals(before)) continue;
                reports.put(now.id(), now);
                found = true;
            }
        }
        if (!found) return false;
        settledTouched = true;
        fold();
        return true;
    }

    /** Whether somebody asked for this report although the board does not go back to its day. */
    private boolean askedFor(NewsReport report, LocalDate day) {
        return further.values().stream().anyMatch(one -> !day.isBefore(one.back()) && one.wanted().test(report));
    }

    private Focus focus(Instrument instrument) {
        return new Focus(instrument.id(), isin(instrument), "", "", Set.of(), "");
    }

    private LocalDate oldest() {
        return today().minusDays(KEPT_DAYS - 1);
    }

    /** The broker's own list for this security, which holds its headlines from before the general list begins. */
    private void askBroker(Inquiries.Errand errand) {
        LiveNews news = broker.get();
        if (news == null || !feed.state().ok()) {
            synchronized (unasked) {
                unasked.put(errand.instrument().id(), errand.instrument());
            }
            errand.unasked();
            return;
        }
        Instant now = clock.instant();
        List<NewsReport> own = List.of();
        try {
            own = news.about(errand.instrument().id()).stream().map(headline -> NewsReport.of(headline, now)).toList();
        } catch (RuntimeException unanswered) {
            LOG.log(System.Logger.Level.DEBUG, "Der Broker nennt keine Meldungen zu einem einzelnen Wert", unanswered);
        }
        List<NewsReport> found = own;
        run(() -> {
            if (bringInFor(focus(errand.instrument()), found) | take(found) | fold()) arrange();
        }).thenRun(errand::answered);
    }

    /** The broker is there: whoever wanted to know something about a security before the login gets its list now. */
    private void askAgain() {
        List<Instrument> missed;
        synchronized (unasked) {
            missed = List.copyOf(unasked.values());
            unasked.clear();
        }
        missed.forEach(this::about);
    }

    /** What the additional sources have on this security; those that may not be asked count with what they said last. */
    private void ask(Inquiries.Errand errand, Predicate<ExternalNewsPort> asked) {
        if (more.get() == null) {
            errand.answered();
            return;
        }
        Feed told = feed;
        Answer answer = answer(told, clock.instant(), (combined, state) -> combined.about(told.headlines(), state, errand.instrument(), asked));
        errand.silent(answer.silent());
        run(() -> {
            // While nobody has read the general lists yet, what is known of the sources would be wrong.
            if (!takeOver(answer, errand.urgent() && !loading)) {
                errand.answered();
            } else if (errand.urgent()) {
                arrange();
                errand.answered();
            } else {
                // Nobody looks at it, so it comes with whatever else comes in now.
                waiting.add(errand::answered);
                arrangeSoon();
            }
        });
    }

    /** Brings in what was kept on a security from the days a list of its news goes back to, so that the two do not differ. */
    private boolean bringInFor(Focus about, List<NewsReport> list) {
        return list.stream().map(this::day).filter(day -> !day.isBefore(oldest())).min(LocalDate::compareTo).map(day -> bringIn(about, day)).orElse(false);
    }

    // --- The broker's public pages -------------------------------------------------------------------

    /** The newest headlines on a security; they are not read again while they are fresh. Called on the thread of the pages. */
    private void readFirstPage(Inquiries.Errand errand) {
        String isin = isin(errand.instrument());
        PublicNews.Kind kind = kind(errand.instrument());
        if (!isin.isEmpty() && kind != null) told(() -> {
            Progress known = progress.get(isin);
            if (known == null || Duration.between(known.at(), clock.instant()).compareTo(PAGE_AGAIN) >= 0) readPage(isin, kind, 0);
        });
        // What was read is taken over by the worker; whatever it is given after that comes later.
        run(() -> { }).thenRun(errand::answered);
    }

    private void readPage(String isin, PublicNews.Kind kind, int page) {
        Instant now = clock.instant();
        Progress known = progress.get(isin);
        PublicNews.Page answer = site.about(isin, kind, page);
        // What is older than the archive keeps would only be thrown away.
        boolean kept = answer.headlines().isEmpty() || !answer.headlines().getLast().time().atZone(zone).toLocalDate().isBefore(oldest());
        progress.put(isin, page == 0 && known != null ? new Progress(known.next(), known.further(), now)
                : new Progress(page + 1, answer.further() && kept, known == null ? now : known.at()));
        read(answer.headlines(), headline -> NewsReport.of(headline, isin, "", now), new Focus("", isin, "", "", Set.of(), ""), now);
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
        Optional<PublicNews.Listing> list = site.next(!feed.state().ok());
        if (list.isEmpty()) return;
        read(list.get().headlines(), headline -> NewsReport.of(headline, "", list.get().category(), now), Focus.none(), now);
        int left = listed.add(list.get().category()) ? most : most - 1;
        if (left > 0) onSite(() -> readList(left));
    }

    /** Reads the public pages that are due now and waits for them, for whoever checks this source; never call it on the screen's thread. */
    public void readSite() {
        CountDownLatch done = new CountDownLatch(1);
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
        on(pages, () -> told(task));
    }

    /** Reads the public pages; when they do not answer, the user hears of it among the sources. */
    private void told(Runnable reading) {
        try {
            reading.run();
        } catch (RuntimeException unreadable) {
            Source before = siteState;
            siteState = new Source(SITE, fromSite.size(), reason(unreadable).isBlank() ? "nicht erreichbar" : reason(unreadable), before == null ? null : before.asOf(), false);
            arrangeSoon();
        }
    }

    /** @param about the security whose page it is; its older news are shown as well, those of a list of everything are not */
    private void read(List<PublicNews.Headline> headlines, Function<PublicNews.Headline, NewsReport> report, Focus about, Instant now) {
        headlines.forEach(headline -> fromSite.add(headline.id()));
        siteState = new Source(SITE, fromSite.size(), "", now, false);
        List<NewsReport> found = headlines.stream().filter(headline -> !headline.time().isAfter(now.plus(Twins.APART))).map(report).toList();
        run(() -> {
            if (about.set()) bringInFor(about, found);
            Twins known = new Twins(reports.values());
            List<NewsReport> read = new ArrayList<>();
            for (NewsReport page : found) {
                if (!day(page).isBefore(reach) || about.set()) read.add(known.of(page).map(twin -> twin.also(page)).orElse(page));
            }
            if (!read.isEmpty()) delivered(now);
            take(read);
            arrange();
        });
    }

    /** A headline first read on a page may arrive from the feed later; from then on it is that report. */
    private boolean fold() {
        List<NewsReport> twins = Twins.fold(reports);
        for (NewsReport twin : twins) if (settledUntil != null && day(twin).isBefore(settledUntil)) settledTouched = true;
        return !twins.isEmpty();
    }

    /** Whoever knows what prices made of a story says so here; it makes stories important. */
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
            read(watching.get() > 0 ? WATCHED : UNWATCHED);
            onSite(this::readLists);
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Nachrichten nicht gelesen", failure);
        }
    }

    /** Asks every source for its general news; not on the worker, because it waits for each. */
    private void readAll(Instant now) {
        Feed told = readBroker(now);
        feed = told;
        if (told.state().ok()) askAgain();
        // The broker answers at once, some of the others take their time.
        List<NewsReport> first = told.state().ok() ? told.headlines().stream().map(headline -> NewsReport.of(headline, now)).toList() : List.of();
        run(() -> {
            if (loading && broker.get() != null) sources = List.of(told.source());
            if (take(first) | fold()) arrange();
        });
        // Whoever read the sources before this desk may have done so before the last subscription was ordered.
        CombinedNews combined = more.get();
        Set<String> running = running();
        if (followed == null && combined != null) combined.readAgain(NewsSubscriptions.PROVIDER);
        Answer all = answer(told, now, (some, state) -> some.combine(told.headlines(), state));
        run(() -> {
            if (followed == null && combined != null) followed = running;
            loading = false;
            takeOver(all, true);
            arrange();
            begun.complete(null);
        });
    }

    private Feed readBroker(Instant now) {
        LiveNews news = broker.get();
        Feed before = feed;
        if (news == null) return new Feed(before.headlines(), NewsSourceState.off(""), before.at());
        try {
            return new Feed(news.fresh(), NewsSourceState.ok(now), now);
        } catch (RuntimeException unreachable) {
            return new Feed(before.headlines(), NewsSourceState.failed(reason(unreachable)), before.at());
        }
    }

    /** A subscription was ordered, cancelled or read: its headlines are taken over now, and no other source is asked for that. */
    private void followAgain() {
        if (followingAgain.getAndSet(true)) return;
        // What is known of the other sources comes with the first look at them.
        begun.thenRun(() -> run(() -> {
            followingAgain.set(false);
            if (more.get() == null) return;
            Set<String> running = running();
            Feed told = feed;
            takeOver(answer(told, clock.instant(), (combined, state) -> combined.combineAgain(NewsSubscriptions.PROVIDER, told.headlines(), state)), true);
            followed = running;
            arrange();
        }));
    }

    private Set<String> running() {
        return orders == null ? Set.of() : orders.origins();
    }

    /** Puts together what the sources say; the broker's headlines alone while there are no others. */
    private Answer answer(Feed told, Instant now, BiFunction<CombinedNews, NewsSourceState, CombinedNews.Result> together) {
        List<NewsReport> read = new ArrayList<>();
        List<Source> states = new ArrayList<>();
        List<String> silent = List.of();
        if (broker.get() != null) states.add(told.source());
        Instant newest = told.state().ok() ? told.at() : null;
        CombinedNews combined = more.get();
        if (combined == null) {
            for (NewsHeadline headline : told.headlines()) read.add(NewsReport.of(headline, now));
        } else {
            try {
                CombinedNews.Result result = together.apply(combined, told.standing(now));
                for (NewsEntry entry : result.entries()) read.addAll(NewsReport.of(entry, now));
                for (CombinedNews.SourceResult source : result.sources()) {
                    boolean fresh = source.state().ok();
                    Instant asOf = source.state().asOf();
                    if (fresh && source.items() > 0 && asOf != null && (newest == null || asOf.isAfter(newest))) newest = asOf;
                    states.add(new Source(source.label(), source.items(), fresh ? "" : source.state().message().isBlank() ? "nicht erreichbar" : source.state().message(),
                            asOf, source.state().status() == NewsSourceState.Status.OFF));
                }
                silent = result.silent();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Zusätzliche Nachrichtenquellen ausgefallen", failure);
                for (NewsHeadline headline : told.headlines()) read.add(NewsReport.of(headline, now));
            }
        }
        return new Answer(read, states, newest, silent);
    }

    /**
     * Puts what sources said among the reports.
     *
     * @param shown whether the user looks at it; then what is known of the sources is on the board as well, also when they
     *              had nothing new
     * @return whether the board is behind now
     */
    private boolean takeOver(Answer answer, boolean shown) {
        boolean behind = take(answer.reports()) | fold();
        if (shown) {
            behind |= !answer.sources().equals(sources);
            sources = answer.sources();
        }
        return (shown || behind) && answer.newest() != null && delivered(answer.newest()) || behind;
    }

    /** @return whether nothing newer had been delivered before */
    private boolean delivered(Instant at) {
        if (readAt != null && !at.isAfter(readAt)) return false;
        readAt = at;
        return true;
    }

    /**
     * Takes over what is new or changed and keeps it.
     *
     * @return whether any of it belongs on the board
     */
    private boolean take(Collection<NewsReport> read) {
        Map<LocalDate, List<NewsReport>> changed = new LinkedHashMap<>();
        boolean shown = false;
        for (NewsReport report : read) {
            NewsReport known = reports.get(report.id());
            NewsReport now = known == null ? report : known.and(report);
            LocalDate day = day(now);
            if (now.equals(known) || day.isBefore(oldest())) continue;
            if (!day.isBefore(reach) || known != null || askedFor(now, day)) {
                reports.put(now.id(), now);
                if (settledUntil != null && day.isBefore(settledUntil)) settledTouched = true;
                shown = true;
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
        return shown;
    }

    private void arrange() {
        try {
            put();
        } finally {
            List<Runnable> told = List.copyOf(waiting);
            waiting.clear();
            told.forEach(Runnable::run);
        }
    }

    private void put() {
        LocalDate live = today().minusDays(LIVE_DAYS - 1);
        Map<String, StoryWeight.Stake> own = stakes.get();
        this.own = Map.copyOf(own);
        NewsInGerman translator = german.get();
        Function<String, Optional<String>> translated = translator::headline;
        Set<String> running = running();
        Collection<NewsReport> wanted = valid(reports.values());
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

    /** Without what only cancelled subscriptions brought. */
    private Collection<NewsReport> valid(Collection<NewsReport> reports) {
        Set<String> running = running();
        return reports.stream().filter(report -> orders == null || !report.cancelled(running)).toList();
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

    private CompletableFuture<Void> run(Runnable task) {
        return on(worker, task);
    }

    /** @return done once the task is over, however it ended */
    private static CompletableFuture<Void> on(ExecutorService thread, Runnable task) {
        CompletableFuture<Void> over = new CompletableFuture<>();
        try {
            thread.execute(() -> {
                try {
                    guarded(task).run();
                } finally {
                    over.complete(null);
                }
            });
        } catch (RejectedExecutionException ended) {
            // The program ends.
            over.complete(null);
        }
        return over;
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
        List.of(general, pages, searches, worker).forEach(ExecutorService::shutdown);
        inquiries.close();
        listeners.clear();
    }
}
