package com.aresstack.aitrader.application.news.reaction;

import com.aresstack.aitrader.application.chart.VenueHours;
import com.aresstack.aitrader.application.news.story.NewsDesk;
import com.aresstack.aitrader.application.news.story.NewsStory;
import com.aresstack.aitrader.application.news.story.StoryWeight;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.HistoricalDataSnapshot;
import com.aresstack.aitrader.domain.HistoryRequest;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.news.NewsTimePrecision;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * What prices made of the news. A window says which reports it shows and gets the answer from memory; what is missing is
 * read in the background, one question after the other, first what is on screen. All reports on a share within the same
 * days are answered by one question for its candles, so a list of forty reports on one share asks three times at most.
 *
 * <p>A price counts at the home exchange of a share. While that is closed and somebody else trades already, e.g. an
 * American share in Germany in the morning, the other place answers until the home exchange does.
 *
 * <p>{@link #follow} also measures recent reports nobody looks at, because a report that moved its share matters
 * ({@link StoryWeight}).
 */
public final class NewsReactions implements AutoCloseable {
    /** Where the prices come from. Every call may wait for the broker; only the thread of this service calls. */
    public interface Prices {
        /**
         * Where a security trades.
         *
         * @param instrument the security itself, on which its trading hours may depend, e.g. those of an index; null when the venue
         *                   alone decides them
         */
        record Place(Instrument instrument, Listing listing) {
        }

        /** The place whose prices count for this security, its home exchange if there is one; empty when nobody lists it. */
        Optional<Place> home(String security);

        /** A place that trades while the home exchange is closed; empty when there is none. */
        default Optional<Place> beside(String security, Place home) {
            return Optional.empty();
        }

        HistoricalDataSnapshot candles(Listing listing, HistoryRequest request);
    }

    /**
     * What did the price of this security make of a report?
     *
     * @param security its ISIN, or its id at the broker
     * @param time     when the report became known
     * @param exact    false when only the day of {@code time} is known
     */
    public record Question(String security, Instant time, boolean exact) {
        public static Question of(NewsStory story, String security) {
            return new Question(security, story.time(), story.reports().stream().anyMatch(report -> report.precision() == NewsTimePrecision.EXACT));
        }
    }

    /** Prices on screen are read again after this time, those that only weigh a report less often. */
    private static final Duration WATCHED = Duration.ofMinutes(5), ASIDE = Duration.ofMinutes(20);
    /** What could not be read is left alone this long. */
    private static final Duration LEFT_ALONE = Duration.ofMinutes(20);
    /** The broker keeps room for what the user does meanwhile. */
    private static final Duration PAUSE = Duration.ofMillis(150);
    /** Reports of the last days with at least this weight may become important by their price; so many companies are asked about. */
    private static final int RECENT_DAYS = 3, WORTH = 3, COMPANIES = 40;
    /** A report about more companies than this is about none of them. */
    private static final int SUBJECTS = 2;
    /** About twenty kilobytes each. */
    private static final int KEPT = 240;
    private static final System.Logger LOG = System.getLogger(NewsReactions.class.getName());

    /** Where a security trades, as far as somebody asked. */
    private record Places(Prices.Place home, Prices.Place beside) {
    }

    /** Something to read next. */
    private record Task(String key, Reading reading) {
    }

    private interface Reading {
        /** @return false when there is nothing to read */
        boolean read();
    }

    private final Prices prices;
    private final Clock clock;
    private final ZoneId zone;
    private final ScheduledExecutorService worker;
    private final Map<String, Places> places = new ConcurrentHashMap<>();
    private final Map<String, PriceCourse> courses = new ConcurrentHashMap<>();
    private final Map<String, Instant> refused = new ConcurrentHashMap<>();
    private final Map<Object, List<Question>> wished = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean working = new AtomicBoolean();
    private volatile List<NewsStory> recent = List.of();
    private volatile boolean online = true;
    private volatile boolean closed;

    /** @param zone where the day of a report without a time of day counts */
    public NewsReactions(Prices prices, Clock clock, ZoneId zone) {
        this(prices, clock, zone, Executors.newSingleThreadScheduledExecutor(task -> {
            Thread thread = new Thread(task, "news-reactions");
            thread.setDaemon(true);
            return thread;
        }));
        worker.scheduleWithFixedDelay(this::start, 20, 20, TimeUnit.SECONDS);
    }

    /** @param worker null when nothing is read by itself, only with {@link #step} */
    NewsReactions(Prices prices, Clock clock, ZoneId zone, ScheduledExecutorService worker) {
        this.prices = prices;
        this.clock = clock;
        this.zone = zone;
        this.worker = worker;
    }

    /** For a program without prices: every question stays without an answer. */
    public static NewsReactions none() {
        return new NewsReactions(new Prices() {
            @Override public Optional<Place> home(String security) {
                return Optional.empty();
            }

            @Override public HistoricalDataSnapshot candles(Listing listing, HistoryRequest request) {
                throw new IllegalStateException("Keine Kurse");
            }
        }, Clock.systemUTC(), ZoneId.systemDefault(), null);
    }

    // --- Asking ----------------------------------------------------------------------------------

    /**
     * What somebody shows now, the most urgent first; it takes the place of what they showed before, and an empty list
     * ends it.
     */
    public void show(Object who, List<Question> questions) {
        synchronized (wished) {
            wished.remove(who);
            if (!questions.isEmpty()) wished.put(who, List.copyOf(questions));
        }
        if (!questions.isEmpty()) start();
    }

    /** What is known now; never waits. Empty as long as nothing is, also for good where nobody lists the security. */
    public Optional<PriceReaction> answer(Question question) {
        Places known = places.get(question.security());
        if (known == null) return Optional.empty();
        Optional<PriceReaction> home = answer(known.home(), question);
        if (known.beside() == null || home.filter(PriceReaction::traded).isPresent()) return home;
        Optional<PriceReaction> beside = answer(known.beside(), question).filter(PriceReaction::traded);
        return beside.isPresent() ? beside : home;
    }

    private Optional<PriceReaction> answer(Prices.Place place, Question question) {
        VenueHours hours = hours(place);
        Instant moment = moment(question, hours);
        // Prices that are too old for the answer by now still tell more than none.
        Set<AggregationPeriod> periods = new LinkedHashSet<>(PriceCourse.periods(moment, hours, clock.instant()));
        periods.addAll(PriceCourse.PERIODS);
        for (AggregationPeriod period : periods) {
            PriceCourse course = courses.get(key(place, period));
            Optional<PriceReaction> found = course == null ? Optional.empty() : course.after(moment, question.exact());
            if (found.isPresent()) return found;
        }
        return Optional.empty();
    }

    /** Whether an answer may still come. */
    public boolean pending(Question question) {
        return worker != null && online && missing(question, WATCHED) != null && answer(question).isEmpty();
    }

    /** Told on the background thread whenever there is a new answer. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Without a connection nobody is asked; what is known stays. */
    public void online(boolean connected) {
        if (connected && !online) refused.clear();
        online = connected;
        if (connected) start();
    }

    // --- What a report weighs --------------------------------------------------------------------

    /** Lets the price say how much a report weighs, also of those nobody looks at. */
    public void follow(NewsDesk desk) {
        desk.moves(this::move);
        desk.onChange(() -> {
            recent = worth(desk.board().stories(), clock.instant().atZone(zone).toLocalDate().minusDays(RECENT_DAYS - 1), zone);
            start();
        });
        Map<String, Integer> told = new HashMap<>();
        onChange(() -> {
            boolean other = false;
            for (NewsStory story : recent) {
                int points = StoryWeight.points(move(story).orElse(0.0));
                Integer before = told.put(story.id(), points);
                other |= points != (before == null ? 0 : before);
            }
            told.keySet().retainAll(recent.stream().map(NewsStory::id).toList());
            if (other) desk.arrangeSoon();
        });
    }

    /** Recent reports about a company that the price may make important, the newest first. */
    static List<NewsStory> worth(Collection<NewsStory> stories, LocalDate from, ZoneId zone) {
        Set<String> companies = new LinkedHashSet<>();
        List<NewsStory> worth = new ArrayList<>();
        for (NewsStory story : stories.stream().sorted(Comparator.comparing(NewsStory::time).reversed()).toList()) {
            if (story.weight() < WORTH || story.time().atZone(zone).toLocalDate().isBefore(from)) continue;
            List<String> subjects = subjects(story).toList();
            if (subjects.isEmpty() || companies.size() >= COMPANIES && !companies.containsAll(subjects)) continue;
            companies.addAll(subjects);
            worth.add(story);
        }
        return worth;
    }

    private static Stream<String> subjects(NewsStory story) {
        List<String> about = story.companies().stream().filter(isin -> story.about("", isin)).toList();
        return about.size() > SUBJECTS ? Stream.empty() : about.stream();
    }

    /** How far the share a report is about went on its first trading day, in percent; of two shares the one that went further. */
    public Optional<Double> move(NewsStory story) {
        return subjects(story).map(isin -> answer(Question.of(story, isin))).flatMap(Optional::stream).map(PriceReaction::first).filter(Objects::nonNull)
                .max(Comparator.comparingDouble(Math::abs));
    }

    // --- Reading ---------------------------------------------------------------------------------

    private void start() {
        if (worker == null || closed || working.getAndSet(true)) return;
        later(0);
    }

    private void later(long millis) {
        try {
            worker.schedule(this::work, millis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException ended) {
            // The program ends.
        }
    }

    private void work() {
        boolean more = false;
        try {
            more = step();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Kurse zu den Nachrichten nicht gelesen", failure);
        }
        if (more) {
            later(PAUSE.toMillis());
            return;
        }
        working.set(false);
        // Somebody may have asked at the very end.
        if (next() != null) start();
    }

    /** Reads what is missing most; false when nothing is. */
    boolean step() {
        Task task = next();
        if (task == null) return false;
        boolean done;
        try {
            done = task.reading().read();
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.DEBUG, "Keine Kurse zu einer Meldung: " + task.key(), unavailable);
            done = false;
        }
        // A connection that broke meanwhile is no fault of the security.
        if (!done && online) refused.put(task.key(), clock.instant());
        if (done) {
            refused.remove(task.key());
            tell();
        }
        return true;
    }

    private void tell() {
        for (Runnable listener : listeners) {
            try {
                listener.run();
            } catch (RuntimeException failure) {
                LOG.log(System.Logger.Level.WARNING, "Ein Fenster konnte die Kurse zu den Nachrichten nicht zeigen", failure);
            }
        }
    }

    private Task next() {
        if (!online || closed) return null;
        List<Question> shown = new ArrayList<>();
        synchronized (wished) {
            // Whoever asked last is looked at now.
            for (List<Question> questions : wished.values()) shown.addAll(0, questions);
        }
        Task task = first(shown, WATCHED);
        if (task != null) return task;
        return first(recent.stream().flatMap(story -> subjects(story).map(isin -> Question.of(story, isin))).toList(), ASIDE);
    }

    private Task first(List<Question> questions, Duration every) {
        for (Question question : questions) {
            Task task = missing(question, every);
            if (task != null) return task;
        }
        return null;
    }

    private Task missing(Question question, Duration every) {
        String security = question.security();
        Places known = places.get(security);
        if (known == null) return left(security) ? null : new Task(security, () -> {
            Optional<Prices.Place> home = prices.home(security);
            home.ifPresent(place -> places.put(security, new Places(place, null)));
            return home.isPresent();
        });
        Task home = due(known.home(), question, every);
        if (home != null || answer(known.home(), question).filter(PriceReaction::traded).isPresent()) return home;
        if (known.beside() != null) return PriceTimes.between(hours(known.beside()), question.time(), clock.instant()) ? due(known.beside(), question, every) : null;
        String beside = security + "/beside";
        return left(beside) ? null : new Task(beside, () -> {
            Optional<Prices.Place> other = prices.beside(security, known.home());
            other.ifPresent(place -> places.put(security, new Places(known.home(), place)));
            return other.isPresent();
        });
    }

    /** The candles that are missing or too old to answer this at one place; null when there is nothing to read. */
    private Task due(Prices.Place place, Question question, Duration every) {
        Instant now = clock.instant();
        VenueHours hours = hours(place);
        Instant moment = moment(question, hours);
        for (AggregationPeriod period : PriceCourse.periods(moment, hours, now)) {
            String key = key(place, period);
            PriceCourse known = courses.get(key);
            boolean old = known == null || known.outdated(now, every);
            if (old && !left(key)) return new Task(key, () -> read(place, period, key));
            // Where nobody had traded for a while before the report, longer candles reach further back.
            if (known != null && known.after(moment, question.exact()).isPresent()) return null;
        }
        return null;
    }

    private boolean read(Prices.Place place, AggregationPeriod period, String key) {
        Instant now = clock.instant();
        PriceCourse course = new PriceCourse(prices.candles(place.listing(), PriceCourse.request(period, now)), hours(place), now);
        if (course.empty()) return false;
        if (courses.size() >= KEPT) {
            courses.entrySet().stream().min(Comparator.comparing(entry -> entry.getValue().readAt())).ifPresent(oldest -> courses.remove(oldest.getKey()));
        }
        courses.put(key, course);
        return true;
    }

    private boolean left(String key) {
        Instant since = refused.get(key);
        return since != null && Duration.between(since, clock.instant()).compareTo(LEFT_ALONE) < 0;
    }

    private static String key(Prices.Place place, AggregationPeriod period) {
        return place.listing().id().value() + "/" + period.wireValue();
    }

    private static VenueHours hours(Prices.Place place) {
        return VenueHours.of(place.instrument(), place.listing());
    }

    /** From when on the price may know: where only the day is told, from its beginning on. */
    private Instant moment(Question question, VenueHours hours) {
        return question.exact() ? question.time() : hours.startOf(question.time().atZone(zone).toLocalDate());
    }

    /** Ends the reading; a question on its way is let go through. */
    @Override public void close() {
        closed = true;
        listeners.clear();
        if (worker != null) worker.shutdown();
    }
}
