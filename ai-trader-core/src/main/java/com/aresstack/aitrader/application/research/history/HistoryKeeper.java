package com.aresstack.aitrader.application.research.history;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Collects the daily bars of whole markets in the background, so that every window that looks at
 * many securities finds them on disk. There is one keeper for the application: whoever needs a
 * market says so with {@link #want}, reads with {@link DailyHistory#stored} and hears about
 * news through {@link #listen}. Nobody else goes through a market on its own.
 *
 * <p>How it works through the wishes:
 * <ol>
 *   <li>markets on screen ({@link #show}): first what is missing, then what a trading day has
 *       overtaken, then every {@value #SHOWN_MINUTES} minutes while the exchange is open;</li>
 *   <li>the other wishes in the order they were made, {@value #FIRST_SESSIONS} trading days each;</li>
 *   <li>the full depth of the wishes that reach further back.</li>
 * </ol>
 * A series is read once and then only topped up, once after each trading day. The keeper asks for
 * one security at a time and leaves room in between; only a market on screen that is still empty
 * is read by several lanes at once. Without a connection it waits, after failures it waits longer
 * each time, and it goes on by itself.
 *
 * <p>All methods may be called from any thread and return at once; listeners are called on the
 * keeper's threads, one message after the other and in the order in which things happened.
 */
public final class HistoryKeeper implements AutoCloseable {
    /** Trading days read first of every wanted security; enough for a year's high and the slowest indicators. */
    public static final int FIRST_SESSIONS = CachedDailyHistory.RECENT_BARS;
    /** The furthest any wish reaches: ten years. */
    public static final int ALL_SESSIONS = CachedDailyHistory.KEPT_BARS;
    static final int SHOWN_MINUTES = 20;

    /** How the collection of one market stands. */
    public enum State {
        /** Everything there is to read is there and up to date. */
        READY,
        LOADING,
        /** No connection; what is stored stays usable. */
        OFFLINE,
        /** The source failed several times; the keeper tries again by itself. */
        WAITING
    }

    /**
     * @param total   members of the market
     * @param stored  members with a year of bars
     * @param current members whose bars include the newest finished trading day
     * @param deep    members read as far back as the longest wish for this market asks
     * @param unknown members the source does not know
     */
    public record Progress(String groupId, String label, State state, int total, int stored, int current, int deep, int unknown) {
        /** Members that can be had at all. */
        public int reachable() {
            return total - unknown;
        }

        /** The share of the reachable members that is up to date, 0 to 1. */
        public double share() {
            return reachable() <= 0 ? 1 : Math.min(1, current / (double) reachable());
        }
    }

    /**
     * The securities of one market whose series changed since the last message.
     *
     * @param newDays   ISINs with additional trading days
     * @param earlier   ISINs read further back than before; what was derived from their latest days still holds
     * @param rewritten ISINs read completely, also because prices were adjusted; what was derived before is void
     * @param lastDay   ISINs of which only the newest, still running day changed
     */
    public record Update(String groupId, Set<String> newDays, Set<String> earlier, Set<String> rewritten, Set<String> lastDay) {
        public Set<String> all() {
            Set<String> all = new LinkedHashSet<>(rewritten);
            all.addAll(earlier);
            all.addAll(newDays);
            all.addAll(lastDay);
            return all;
        }
    }

    public interface Listener {
        default void progressed(Progress progress) { }

        default void updated(Update update) { }
    }

    /**
     * How much room the keeper leaves between two requests.
     *
     * @param shown    for a market on screen that only gets topped up
     * @param standing for markets nobody looks at
     * @param deep     for the years beyond the first
     * @param settle   how long after the start markets nobody looks at wait
     * @param lanes    requests at the same time while a market on screen is still empty
     */
    public record Pace(Duration shown, Duration standing, Duration deep, Duration settle, int lanes) {
        public static Pace gentle() {
            return new Pace(Duration.ofMillis(60), Duration.ofMillis(250), Duration.ofMillis(700), Duration.ofSeconds(8), 3);
        }

        /** For data that costs nothing, such as the invented markets of the demo mode. */
        public static Pace immediate() {
            return new Pace(Duration.ZERO, Duration.ZERO, Duration.ofMillis(2), Duration.ZERO, 2);
        }
    }

    private record Key(String market, String isin) {
        static Key of(HomeMarket market, String isin) {
            return new Key(market.id(), isin.toUpperCase(Locale.ROOT));
        }
    }

    private record Want(String owner, String group, int sessions) { }

    /** What is known of a stored series without holding it. */
    private record Stand(LocalDate since, Instant checkedAt) {
        static Stand of(DailySeries series) {
            return new Stand(series.since(), series.checkedAt());
        }
    }

    private enum Urgency { EMPTY_ON_SCREEN, SHOWN, STANDING, DEEP }

    private record Task(HistoryGroup.Member member, Key key, int sessions, Urgency urgency) { }

    private record Read(HistoryGroup group, long at) { }

    /** What one look at the markets found out. The changed securities are told first. */
    private record Message(List<Progress> news, List<Update> changed) { }

    private static final long GROUP_REUSE = Duration.ofMinutes(5).toNanos();
    private static final long UNKNOWN_AGAIN = Duration.ofHours(12).toNanos();
    private static final long FAILED_AGAIN = Duration.ofMinutes(5).toNanos();
    /** The same security is never asked for twice in a row, whatever the rules below conclude. */
    private static final long SAME_AGAIN = Duration.ofMinutes(1).toNanos();
    private static final long UPDATE_EVERY = Duration.ofMillis(800).toNanos();
    private static final Duration IDLE = Duration.ofSeconds(30);
    private static final int PATIENCE = 3;
    private static final long[] BACK_OFF_SECONDS = {10, 30, 60, 120, 300};

    private final CachedDailyHistory history;
    private final Function<String, Optional<HistoryGroup>> groups;
    private final BooleanSupplier online;
    private final Clock clock;
    private final LongSupplier ticker;
    private final Pace pace;
    private final List<Listener> listeners = new CopyOnWriteArrayList<>();
    private final Map<String, Progress> latest = new ConcurrentHashMap<>();
    /** Filled under this keeper's monitor, so it is in the order in which things happened. */
    private final Queue<Message> outbox = new ConcurrentLinkedQueue<>();
    private final AtomicBoolean telling = new AtomicBoolean();

    /** Guards wishes and windows; held only for a moment, so the interface thread never waits. */
    private final Object wishes = new Object();
    private final Map<String, Want> wants = new LinkedHashMap<>();
    /** Owner to market, the window that came last at the end. */
    private final Map<String, String> shown = new LinkedHashMap<>();
    private boolean regroup;
    private boolean wake;
    private long changes;
    private boolean closed;
    private final List<Thread> threads = new ArrayList<>();

    // Everything below is guarded by this keeper's monitor and used on its threads only.
    private final Map<String, Read> read = new HashMap<>();
    private final Map<Key, Optional<Stand>> stands = new HashMap<>();
    private final Map<Key, Long> notBefore = new HashMap<>();
    private final Set<Key> unknown = new HashSet<>();
    private final Set<Key> busy = new HashSet<>();
    /** What happened to which security since the last message. Whose market that concerns is looked up when it is told. */
    private final Map<Key, Set<CachedDailyHistory.Change>> altered = new HashMap<>();
    private long updatedAt;
    private int failures;
    private long pausedUntil;
    /** Markets nobody looks at are left alone for a while from here on. */
    private long quietFrom;

    /** @param groups the members of a market by its id; empty while they are not known */
    public HistoryKeeper(CachedDailyHistory history, Function<String, Optional<HistoryGroup>> groups, BooleanSupplier online,
                         Clock clock, Pace pace) {
        this(history, groups, online, clock, pace, System::nanoTime);
    }

    HistoryKeeper(CachedDailyHistory history, Function<String, Optional<HistoryGroup>> groups, BooleanSupplier online,
                  Clock clock, Pace pace, LongSupplier ticker) {
        this.history = history;
        this.groups = groups;
        this.online = online;
        this.clock = clock;
        this.pace = pace;
        this.ticker = ticker;
        this.quietFrom = ticker.getAsLong();
        this.pausedUntil = quietFrom;
        this.updatedAt = quietFrom;
        history.onChecked(this::checked);
    }

    // ---- what the rest of the application says

    /**
     * Keep the daily bars of this market from now on. The same owner's later wish for the market
     * replaces the earlier one.
     *
     * @param sessions trading days back, at most {@link #ALL_SESSIONS}
     */
    public void want(String owner, String groupId, int sessions) {
        synchronized (wishes) {
            wants.put(owner + "|" + groupId, new Want(owner, groupId, Math.min(ALL_SESSIONS, Math.max(1, sessions))));
        }
        signal();
    }

    /** The owner no longer needs this market. What is stored stays. */
    public void forget(String owner, String groupId) {
        synchronized (wishes) {
            wants.remove(owner + "|" + groupId);
        }
        signal();
    }

    /** The owner's window shows this market now, instead of the one it showed before; it comes first. */
    public void show(String owner, String groupId) {
        synchronized (wishes) {
            shown.remove(owner);
            if (groupId != null) shown.put(owner, groupId);
        }
        signal();
    }

    /** The owner's window is closed or out of sight. */
    public void hide(String owner) {
        show(owner, null);
    }

    /** The members of some markets may have changed, for example a watchlist. */
    public void regroup() {
        synchronized (wishes) {
            regroup = true;
        }
        signal();
    }

    /** The connection is there or back: no need to wait any longer, but the windows load first. */
    public void wake() {
        synchronized (wishes) {
            wake = true;
        }
        signal();
    }

    /** How the market stands; empty until the keeper first looked at it. */
    public Optional<Progress> progress(String groupId) {
        return Optional.ofNullable(latest.get(groupId));
    }

    /** @return ends the subscription */
    public Runnable listen(Listener listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** Begin to work; without it nothing is ever read. */
    public void start() {
        synchronized (wishes) {
            if (closed || !threads.isEmpty()) return;
            for (int lane = 0; lane < Math.max(1, pace.lanes()); lane++) {
                boolean helper = lane > 0;
                Thread thread = new Thread(() -> run(helper), "daily-history-" + (lane + 1));
                thread.setDaemon(true);
                thread.setPriority(Thread.MIN_PRIORITY);
                threads.add(thread);
            }
            threads.forEach(Thread::start);
        }
    }

    @Override public void close() {
        synchronized (wishes) {
            closed = true;
            threads.forEach(Thread::interrupt);
        }
        signal();
    }

    // ---- the lanes

    private void signal() {
        synchronized (wishes) {
            changes++;
            wishes.notifyAll();
        }
    }

    private void run(boolean helper) {
        while (true) {
            long seen;
            synchronized (wishes) {
                if (closed) return;
                seen = changes;
            }
            Duration rest;
            boolean worked;
            try {
                Optional<Duration> done = step(helper);
                worked = done.isPresent();
                rest = done.orElse(IDLE);
            } catch (RuntimeException unexpected) {
                System.getLogger(HistoryKeeper.class.getName()).log(System.Logger.Level.WARNING, "Tageskurse: Durchgang fehlgeschlagen.", unexpected);
                worked = false;
                rest = IDLE;
            }
            try {
                if (worked) {
                    if (!rest.isZero()) Thread.sleep(rest.toMillis());
                } else {
                    synchronized (wishes) {
                        if (!closed && changes == seen) wishes.wait(helper ? IDLE.toMillis() : until(rest));
                    }
                }
            } catch (InterruptedException interrupted) {
                return;
            }
        }
    }

    /** Not longer than the pause after failures or the quiet time at the start still lasts. */
    private synchronized long until(Duration rest) {
        long now = ticker.getAsLong();
        long wait = rest.toMillis();
        for (long moment : new long[] {pausedUntil, quietFrom + pace.settle().toNanos()}) {
            if (moment > now) wait = Math.min(wait, (moment - now) / 1_000_000 + 1);
        }
        // Without a connection a look every few seconds costs nothing.
        return online.getAsBoolean() ? Math.max(1, wait) : Math.min(wait, 3_000);
    }

    /**
     * Reads the next security that needs it. Tests call it step by step.
     *
     * @return how long to rest afterwards; empty when there is nothing to do at the moment
     */
    Optional<Duration> step(boolean helper) {
        List<Want> standing;
        List<String> visible;
        boolean forgetGroups, awake;
        synchronized (wishes) {
            standing = List.copyOf(wants.values());
            visible = new ArrayList<>(new LinkedHashSet<>(List.copyOf(shown.values()).reversed()));
            forgetGroups = regroup;
            awake = wake;
            regroup = false;
            wake = false;
        }
        Task task = null;
        boolean reachable = online.getAsBoolean();
        synchronized (this) {
            long tick = ticker.getAsLong();
            if (forgetGroups) read.clear();
            if (awake) {
                failures = 0;
                pausedUntil = tick;
                quietFrom = tick;
            }
            if (reachable && tick - pausedUntil >= 0) task = next(standing, visible, helper, tick);
            if (task != null) busy.add(task.key());
            // A market nobody has looked at yet says at once how much there is to do.
            boolean first = visible.stream().anyMatch(id -> !latest.containsKey(id));
            boolean rest = task == null && !altered.isEmpty();
            List<Progress> news = rest || !helper && (task == null || first) ? survey(standing, visible, reachable, tick) : List.of();
            outbox.add(new Message(news, rest ? flush(tick, true) : List.of()));
        }
        tell();
        if (task == null) return Optional.empty();

        HistoryGroup.Member member = task.member();
        RuntimeException failure = null;
        Optional<DailySeries> series = Optional.empty();
        try {
            series = history.series(member.isin(), member.name(), member.market(), task.sessions());
        } catch (RuntimeException failed) {
            failure = failed;
        }
        synchronized (this) {
            long tick = ticker.getAsLong();
            busy.remove(task.key());
            if (failure != null) {
                failures++;
                notBefore.put(task.key(), tick + FAILED_AGAIN);
                if (failures >= PATIENCE) {
                    int step = Math.min(BACK_OFF_SECONDS.length - 1, failures - PATIENCE);
                    pausedUntil = tick + Duration.ofSeconds(BACK_OFF_SECONDS[step]).toNanos();
                }
            } else if (series.isPresent()) {
                failures = 0;
                unknown.remove(task.key());
                stands.put(task.key(), Optional.of(Stand.of(series.get())));
                notBefore.put(task.key(), tick + SAME_AGAIN);
            } else if (online.getAsBoolean()) {
                failures = 0;
                unknown.add(task.key());
                notBefore.put(task.key(), tick + UNKNOWN_AGAIN);
            }
            List<Progress> news = survey(standing, visible, online.getAsBoolean(), tick);
            outbox.add(new Message(news, flush(tick, false)));
        }
        tell();
        return Optional.of(switch (task.urgency()) {
            case EMPTY_ON_SCREEN -> Duration.ZERO;
            case SHOWN -> pace.shown();
            case STANDING -> pace.standing();
            case DEEP -> pace.deep();
        });
    }

    /**
     * One lane speaks for all of them, the others go on: an older state told after a newer one would stand until
     * the next look, and a market that is complete would seem to be loading all that time.
     */
    private void tell() {
        while (!outbox.isEmpty() && telling.compareAndSet(false, true)) {
            try {
                for (Message message = outbox.poll(); message != null; message = outbox.poll()) tell(message);
            } finally {
                telling.set(false);
            }
        }
    }

    private void tell(Message message) {
        for (Update update : message.changed()) for (Listener listener : listeners) listener.updated(update);
        for (Progress progress : message.news()) {
            if (!progress.equals(latest.put(progress.groupId(), progress))) {
                for (Listener listener : listeners) listener.progressed(progress);
            }
        }
    }

    // ---- what comes next

    /** One moment, seen from every market: worked out once, because hundreds of members ask the same. */
    private static final class Moment {
        private final Instant now;
        private final Map<String, Instant> finals = new HashMap<>();
        private final Map<String, Boolean> open = new HashMap<>();

        Moment(Instant now) {
            this.now = now;
        }

        boolean covers(Stand stand, HomeMarket market, int sessions) {
            return !stand.since().isAfter(CachedDailyHistory.firstDay(now.atZone(market.zone()).toLocalDate(), sessions));
        }

        /** A trading day has ended since the series was last checked. */
        boolean overtaken(Stand stand, HomeMarket market) {
            return stand.checkedAt().isBefore(finals.computeIfAbsent(market.id(), id -> SessionTimes.finalSince(market, now)))
                    && !justChecked(stand);
        }

        /** The market trades and the prices on screen are some time old. */
        boolean stale(Stand stand, HomeMarket market) {
            return open.computeIfAbsent(market.id(), id -> SessionTimes.open(market, now)) && !justChecked(stand);
        }

        private boolean justChecked(Stand stand) {
            return Duration.between(stand.checkedAt(), now).compareTo(Duration.ofMinutes(SHOWN_MINUTES)) < 0;
        }
    }

    private Task next(List<Want> standing, List<String> visible, boolean helper, long tick) {
        Moment now = new Moment(clock.instant());
        for (String id : visible) {
            Task task = first(id, FIRST_SESSIONS, now, tick, Urgency.EMPTY_ON_SCREEN);
            if (task != null) return task;
        }
        if (helper) return null;
        for (String id : visible) {
            Task task = first(id, FIRST_SESSIONS, now, tick, Urgency.SHOWN);
            if (task != null) return task;
        }
        if (tick - quietFrom < pace.settle().toNanos()) return null;
        for (Want want : standing) {
            Task task = first(want.group(), Math.min(want.sessions(), FIRST_SESSIONS), now, tick, Urgency.STANDING);
            if (task != null) return task;
        }
        for (Want want : standing) {
            if (want.sessions() <= FIRST_SESSIONS) continue;
            Task task = first(want.group(), want.sessions(), now, tick, Urgency.DEEP);
            if (task != null) return task;
        }
        return null;
    }

    private Task first(String groupId, int sessions, Moment now, long tick, Urgency urgency) {
        HistoryGroup group = group(groupId, tick);
        if (group == null) return null;
        for (HistoryGroup.Member member : group.members()) {
            Key key = Key.of(member.market(), member.isin());
            if (busy.contains(key)) continue;
            Long rest = notBefore.get(key);
            if (rest != null && tick - rest < 0) continue;
            Optional<Stand> stand = stand(key, member);
            boolean due = stand.isEmpty() || !now.covers(stand.get(), member.market(), sessions)
                    || urgency != Urgency.DEEP && now.overtaken(stand.get(), member.market())
                    || urgency == Urgency.SHOWN && now.stale(stand.get(), member.market());
            if (due) return new Task(member, key, sessions, urgency);
        }
        return null;
    }

    private Optional<Stand> stand(Key key, HistoryGroup.Member member) {
        return stands.computeIfAbsent(key, missing -> history.head(member.isin(), member.market()).map(Stand::of));
    }

    private HistoryGroup group(String id, long tick) {
        Read known = read.get(id);
        if (known != null && tick - known.at() < GROUP_REUSE) return known.group();
        HistoryGroup group;
        try {
            group = groups.apply(id).orElse(null);
        } catch (RuntimeException unavailable) {
            group = null;
        }
        if (group == null && known != null) group = known.group();
        read.put(id, new Read(group, tick));
        return group;
    }

    // ---- what is told

    /** Every market somebody wants or looks at, as it stands now. */
    private List<Progress> survey(List<Want> standing, List<String> visible, boolean reachable, long tick) {
        Map<String, Integer> asked = new LinkedHashMap<>();
        for (String id : visible) asked.merge(id, FIRST_SESSIONS, Math::max);
        for (Want want : standing) asked.merge(want.group(), want.sessions(), Math::max);
        Moment now = new Moment(clock.instant());
        boolean waiting = tick - pausedUntil < 0;
        List<Progress> news = new ArrayList<>();
        asked.forEach((id, sessions) -> {
            HistoryGroup group = group(id, tick);
            if (group == null) return;
            int stored = 0, current = 0, deep = 0, missing = 0;
            for (HistoryGroup.Member member : group.members()) {
                Key key = Key.of(member.market(), member.isin());
                if (unknown.contains(key)) {
                    missing++;
                    continue;
                }
                Optional<Stand> stand = stand(key, member);
                if (stand.isEmpty() || !now.covers(stand.get(), member.market(), Math.min(sessions, FIRST_SESSIONS))) continue;
                stored++;
                if (!now.overtaken(stand.get(), member.market())) current++;
                if (now.covers(stand.get(), member.market(), sessions)) deep++;
            }
            int total = group.members().size();
            State state = current >= total - missing ? State.READY : !reachable ? State.OFFLINE : waiting ? State.WAITING : State.LOADING;
            news.add(new Progress(id, group.label(), state, total, stored, current, deep, missing));
        });
        return news;
    }

    /** Somebody asked the source for a series, the keeper itself or another part of the application. */
    private void checked(HomeMarket market, DailySeries series, CachedDailyHistory.Change change) {
        Key key = Key.of(market, series.isin());
        boolean own;
        synchronized (this) {
            own = busy.contains(key);
            stands.put(key, Optional.of(Stand.of(series)));
            unknown.remove(key);
            if (change != CachedDailyHistory.Change.NOTHING) altered.computeIfAbsent(key, security -> EnumSet.noneOf(CachedDailyHistory.Change.class)).add(change);
        }
        if (!own) signal();
    }

    /**
     * What changed since the last message, collected so that a market does not cause hundreds of them. Comes after a {@link #survey}:
     * only then all markets are known, and a change that finds none it belongs to is gone.
     */
    private List<Update> flush(long tick, boolean now) {
        if (altered.isEmpty() || !now && tick - updatedAt < UPDATE_EVERY) return List.of();
        updatedAt = tick;
        List<Update> ready = new ArrayList<>();
        read.forEach((id, known) -> {
            if (known.group() == null) return;
            Update update = new Update(id, new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>(), new LinkedHashSet<>());
            for (HistoryGroup.Member member : known.group().members()) {
                for (CachedDailyHistory.Change change : altered.getOrDefault(Key.of(member.market(), member.isin()), Set.of())) {
                    (switch (change) {
                        case NEW_DAYS -> update.newDays();
                        case EARLIER_DAYS -> update.earlier();
                        case REWRITTEN -> update.rewritten();
                        default -> update.lastDay();
                    }).add(member.isin());
                }
            }
            if (!update.all().isEmpty()) ready.add(update);
        });
        altered.clear();
        return ready;
    }
}
