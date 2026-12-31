package com.aresstack.aitrader.application.alerts;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.data.VenueCalendars;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.alerts.Alert;
import com.aresstack.aitrader.domain.alerts.AlertCondition;
import com.aresstack.aitrader.domain.alerts.AlertHit;
import com.aresstack.aitrader.domain.alerts.AlertMemory;
import com.aresstack.aitrader.domain.alerts.AlertNeed;
import com.aresstack.aitrader.domain.alerts.Distance;
import com.aresstack.aitrader.domain.alerts.Finding;
import com.aresstack.aitrader.domain.alerts.Happening;
import com.aresstack.aitrader.domain.alerts.Spot;
import com.aresstack.aitrader.domain.alerts.conditions.UnknownCondition;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import java.util.stream.Collectors;

/**
 * Keeps the alarms, watches for them and says when one has gone off. All alarms on one venue share one price
 * subscription. What happened while the program was off, the computer slept or the connection was gone is made
 * up for with candles, so an alarm is never dead without anybody noticing.
 *
 * <p>Thread-safe; no call blocks. Whoever runs it calls {@link #start} once and {@link #tick} every few
 * seconds. Listeners are called on the thread on which something happened and hand over quickly.
 */
public final class AlertDesk implements AutoCloseable {
    /** Shorter interruptions are none: the next price tells what happened in between. */
    static final Duration GAP = Duration.ofMinutes(2);
    /** Conditions that look at candles are asked at most this often while prices come in. */
    private static final Duration CALM = Duration.ofSeconds(1);
    private static final Duration SAVE_WATCH = Duration.ofMinutes(5);
    /** Without candles for the missed time the desk goes on after so many attempts and tells what it finds then. */
    private static final int ATTEMPTS = 3;
    /** From so many venues candles are asked for at the same time; a long list must not ask for all of its securities at once. */
    private static final int LOADING = 6;
    private static final System.Logger LOG = System.getLogger(AlertDesk.class.getName());

    private final Object lock = new Object();
    /** Held while the alarms are written down; taken before {@link #lock}, never the other way round. */
    private final Object writing = new Object();
    private final AlertKinds kinds;
    private final AlertStore store;
    private final AlertMarket market;
    private final Clock clock;
    private final Executor worker;
    private final List<Runnable> changeListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<List<Alert>>> hitListeners = new CopyOnWriteArrayList<>();
    private final List<Consumer<List<Alert>>> addListeners = new CopyOnWriteArrayList<>();

    private final Map<String, Alert> alerts = new LinkedHashMap<>();
    private final Map<String, AlertFeed> feeds = new HashMap<>();
    private final Map<String, Poll> polls = new LinkedHashMap<>();
    private final Map<String, Asked> asked = new HashMap<>();
    /** Alarms whose missed time could not be looked up: the next price tells what had happened, not what happens now. */
    private final Set<String> late = new HashSet<>();
    private final Map<String, Instant> venueRetry = new HashMap<>();
    private final Set<String> venueSearch = new HashSet<>();
    /** How the securities of the lists stand, as somebody asked last; forgotten with every step but a price. */
    private final Map<String, Judged> judged = new HashMap<>();
    /** What went off in the missed time; told in one piece once everything has been looked at. */
    private final List<Alert> missed = new ArrayList<>();
    private volatile AlertLists lists = AlertLists.none();
    private Subscription listening = () -> { };
    private boolean started;
    private Instant begun = Instant.EPOCH;
    private boolean closed;
    private boolean connected = true;
    private long minute;
    private boolean unsaved;
    private boolean saving;
    private Instant saved = Instant.EPOCH;

    /** When a condition was asked last: by the clock of the market, and by that of the computer it is work for. */
    private record Asked(Instant time, long nanos) {
    }

    /** How a security of a list stood at a price. */
    private record Judged(Alert alert, Spot spot, AlertView view) {
    }

    /** A source that is asked now and then. */
    private static final class Poll {
        final AlertSource source;
        Instant next = Instant.EPOCH;
        boolean running;
        boolean failed;
        /** The alarms it has been asked for; a new one is a reason to ask at once. */
        Set<String> known = Set.of();

        Poll(AlertSource source) {
            this.source = source;
        }
    }

    /** What has to be done after the lock is given back. */
    private static final class Step {
        final List<Runnable> jobs = new ArrayList<>();
        final List<Alert> hits = new ArrayList<>();
        final List<Alert> added = new ArrayList<>();
        boolean changed;
        /** Only a price came: prices come often and change nothing about who needs which. */
        boolean quote;
    }

    /** @param worker runs everything that may block */
    public AlertDesk(AlertKinds kinds, AlertStore store, AlertMarket market, Clock clock, Executor worker) {
        this.kinds = Objects.requireNonNull(kinds, "kinds");
        this.store = Objects.requireNonNull(store, "store");
        this.market = Objects.requireNonNull(market, "market");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.worker = Objects.requireNonNull(worker, "worker");
    }

    public AlertKinds kinds() {
        return kinds;
    }

    public AlertDesk source(AlertSource source) {
        synchronized (lock) {
            polls.put(source.name(), new Poll(source));
        }
        return this;
    }

    /** From where the desk learns what is on the lists an alarm can be for. To be said before it starts. */
    public AlertDesk lists(AlertLists known) {
        listening.close();
        lists = Objects.requireNonNull(known, "known");
        listening = known.onChange(() -> step(step -> step.changed = true));
        return this;
    }

    public AlertLists lists() {
        return lists;
    }

    /** Reads the kept alarms and begins to watch. Alarms set before that wait until it has happened. */
    public void start() {
        start(() -> { });
    }

    /** @param ready called on the worker once the kept alarms are there */
    public void start(Runnable ready) {
        execute(() -> {
            begin(store.load());
            run(ready);
        });
    }

    private void begin(List<AlertStore.Stored> stored) {
        step(step -> {
            if (started) return;
            started = true;
            begun = clock.instant();
            for (AlertStore.Stored one : stored) {
                try {
                    alerts.putIfAbsent(one.id(), one.alert(kinds));
                } catch (RuntimeException unreadable) {
                    LOG.log(System.Logger.Level.WARNING, "Ein gespeicherter Alarm ist nicht lesbar.", unreadable);
                }
            }
            step.changed = !alerts.isEmpty();
        });
        tick();
    }

    // ---- the alarms -------------------------------------------------------------------------------------

    public Alert add(AlertRequest request) {
        return addAll(List.of(request)).getFirst();
    }

    /** Several at once count as one step: the user is told once. */
    public List<Alert> addAll(List<AlertRequest> requests) {
        return put(requests, false, true);
    }

    /**
     * What the program sets by itself, e.g. for every knock-out product the user holds. It stands in the list with whoever has
     * set it; nobody is told, because nobody has asked for anything just now.
     */
    public List<Alert> addUnasked(List<AlertRequest> requests) {
        return put(requests, false, false);
    }

    /** An alarm somebody else thinks useful; it watches nothing until the user has agreed. */
    public Alert propose(AlertRequest request) {
        return put(List.of(request), true, true).getFirst();
    }

    private List<Alert> put(List<AlertRequest> requests, boolean proposed, boolean told) {
        List<Alert> added = new ArrayList<>();
        step(step -> {
            Instant now = clock.instant();
            for (AlertRequest request : requests) {
                boolean replaced = !request.key().isEmpty() && alerts.values().removeIf(earlier -> earlier.key().equals(request.key()));
                Alert alert = set(request, proposed, now, step);
                added.add(alert);
                if (told && !replaced) step.added.add(alert);
            }
        });
        return List.copyOf(added);
    }

    private Alert set(AlertRequest request, boolean proposed, Instant now, Step step) {
        Alert alert = new Alert(freeId(), request.instrument(), request.listing(), request.condition(), request.note(), request.by(),
                request.key(), request.everyTime(), request.until(), true, proposed, now, null, AlertMemory.EMPTY, now, null);
        alerts.put(alert.id(), alert);
        look(alert, now, step);
        changed(step);
        return alerts.get(alert.id());
    }

    private String freeId() {
        String id;
        do id = Integer.toString(RandomGenerator.getDefault().nextInt(46_656, 1_679_616), 36); while (alerts.containsKey(id));
        return id;
    }

    /**
     * By its id or by the key it was set with. A hit names the alarm of its security also where that belongs to one for a
     * whole list; whatever is done with such a part, except taking notice of it, is done with the whole.
     */
    public Optional<Alert> find(String idOrKey) {
        synchronized (lock) {
            return Optional.ofNullable(get(idOrKey));
        }
    }

    private Alert get(String idOrKey) {
        if (idOrKey == null || idOrKey.isBlank()) return null;
        Alert alert = alerts.get(idOrKey);
        if (alert != null) return alert;
        for (Alert other : alerts.values()) if (other.key().equals(idOrKey)) return other;
        return null;
    }

    /** The alarm itself, or the one for a whole list it is a part of. */
    private Alert whole(String idOrKey) {
        Alert alert = get(idOrKey);
        return alert == null || alert.partOf().isEmpty() ? alert : alerts.get(alert.partOf());
    }

    /** Every alarm, in the order in which they were set. One for a whole list is one alarm. */
    public List<Alert> all() {
        synchronized (lock) {
            return alerts.values().stream().filter(alert -> alert.partOf().isEmpty()).toList();
        }
    }

    /** What has gone off and has not been confirmed, also one security of a list; in the order in which they were set. */
    public List<Alert> unseen() {
        synchronized (lock) {
            return alerts.values().stream().filter(Alert::unseen).toList();
        }
    }

    /** The alarms on this security that are being watched or proposed; not those for a list it is on, see {@link #covering}. */
    public List<Alert> alerts(Instrument instrument) {
        return on(instrument, alert -> alert.partOf().isEmpty());
    }

    /** What the alarms for whole lists watch of this security, one for each of them. */
    public List<Alert> covering(Instrument instrument) {
        return on(instrument, alert -> !alert.partOf().isEmpty());
    }

    private List<Alert> on(Instrument instrument, Predicate<Alert> wanted) {
        if (instrument == null) return List.of();
        Instant now = clock.instant();
        synchronized (lock) {
            return alerts.values().stream().filter(alert -> alert.instrument() != null && alert.instrument().id().equals(instrument.id())
                    && alert.on() && !alert.expired(now) && wanted.test(alert)).toList();
        }
    }

    /**
     * Every alarm with how it stands, the nearest first. One for a whole list stands there once, with the security that is
     * nearest; what has gone off of it stands there beside it until the user has seen it.
     */
    public List<AlertView> views() {
        Instant now = clock.instant();
        synchronized (lock) {
            Map<String, List<AlertView>> parts = parts(now);
            return alerts.values().stream().filter(alert -> alert.partOf().isEmpty() || alert.unseen())
                    .map(alert -> view(alert, parts.get(alert.id()), now)).sorted(AlertView.NEAREST_FIRST).toList();
        }
    }

    /** What single securities of whole lists have reported so far, also when the user has seen it; the newest first. */
    public List<AlertView> reported() {
        Instant now = clock.instant();
        synchronized (lock) {
            return alerts.values().stream().filter(alert -> !alert.partOf().isEmpty() && alert.last() != null).map(alert -> part(alert, now))
                    .sorted(Comparator.comparing((AlertView view) -> view.alert().last().time()).reversed()).toList();
        }
    }

    public Optional<AlertView> view(String idOrKey) {
        synchronized (lock) {
            Instant now = clock.instant();
            return Optional.ofNullable(get(idOrKey)).map(alert -> view(alert, ListMembers.whole(alert) ? parts(now).get(alert.id()) : null, now));
        }
    }

    /** How the parts of the alarms for whole lists stand, by the id of the whole. */
    private Map<String, List<AlertView>> parts(Instant now) {
        Map<String, List<AlertView>> parts = new HashMap<>();
        for (Alert alert : alerts.values()) {
            if (!alert.partOf().isEmpty()) parts.computeIfAbsent(alert.partOf(), id -> new ArrayList<>()).add(part(alert, now));
        }
        return parts;
    }

    /** They are many, and whoever shows alarms asks every second: at the same price what was worked out a moment ago still holds. */
    private AlertView part(Alert alert, Instant now) {
        AlertFeed feed = feedOf(alert);
        Spot spot = feed == null ? null : feed.spot;
        Judged known = judged.get(alert.id());
        if (known == null || known.alert() != alert || known.spot() != spot) judged.put(alert.id(), known = new Judged(alert, spot, view(alert, now)));
        return known.view();
    }

    /** @param parts of an alarm for a whole list; null for any other one, and where there are none */
    private AlertView view(Alert alert, List<AlertView> parts, Instant now) {
        AlertView view = alert.partOf().isEmpty() ? view(alert, now) : part(alert, now);
        return !ListMembers.whole(alert) ? view : ListMembers.view(view, lists.find(ListMembers.list(alert)).orElse(null), parts == null ? List.of() : parts);
    }

    /**
     * For whoever lets the user enter an alarm: what it would do as it stands.
     *
     * @param arrived called on the worker when more is known than at the last answer
     */
    public AlertOutlook outlook(Runnable arrived) {
        return new AlertOutlook(market, clock, worker, arrived);
    }

    /**
     * The same at once, for a caller that may wait, e.g. an advisor's tool: the candles it takes are fetched first.
     *
     * @param spot the price of the request's own venue now, or null while it is not known
     */
    public AlertPreview preview(AlertRequest request, Spot spot) {
        AlertOutlook outlook = new AlertOutlook(market, clock, Runnable::run, () -> { });
        outlook.of(request, spot);
        return outlook.of(request, spot);
    }

    /**
     * Another condition, note or end for an alarm; it is watched anew from now on. One that is being watched and goes on
     * waiting for the same keeps what it has seen: a new note does not make a falling price begin again.
     */
    public Optional<Alert> change(String id, AlertRequest request) {
        return edit(this::whole, id, (alert, now) -> {
            if (alert.armed(now) && goesOn(alert, request)) return alert.confirmed().with(request.note(), request.everyTime(), request.until());
            return new Alert(alert.id(), request.instrument(), request.listing(), request.condition(), request.note(),
                    alert.by(), alert.key(), request.everyTime(), request.until(), true, false, now, null, AlertMemory.EMPTY, now,
                    alert.last() == null ? null : alert.last().confirmed());
        });
    }

    private static boolean goesOn(Alert alert, AlertRequest request) {
        if (!Objects.equals(alert.instrument(), request.instrument()) || request.listing() != null && !request.listing().equals(alert.listing())) return false;
        Map<String, String> before = alert.condition().settings(), after = request.condition().settings();
        return alert.condition().kind().equals(request.condition().kind()) && before.keySet().equals(after.keySet())
                && before.entrySet().stream().allMatch(setting -> same(setting.getValue(), after.get(setting.getKey())));
    }

    /** "98.5" and "98.50" are the same price. */
    private static boolean same(String one, String other) {
        if (Objects.equals(one, other)) return true;
        try {
            return new BigDecimal(one).compareTo(new BigDecimal(other)) == 0;
        } catch (NumberFormatException | NullPointerException words) {
            return false;
        }
    }

    /** Its line was dragged to another price; empty when it has none to move. */
    public Optional<Alert> move(String id, BigDecimal price) {
        return edit(this::whole, id, (alert, now) -> {
            AlertFeed feed = feedOf(alert);
            AlertCondition moved = alert.condition().moved(price, feed == null || feed.spot == null ? null : feed.spot.price()).orElse(null);
            if (moved == null) return null;
            return alert.on() && !alert.proposed() ? alert.with(moved).armedAt(now, null) : alert.with(moved);
        });
    }

    /** Switches it on, watched anew from now on; also takes over a proposal. */
    public void arm(String id) {
        edit(this::whole, id, (alert, now) -> {
            Alert armed = alert.armedAt(now, null);
            // An end that has passed would switch it off again at once.
            return armed.expired(now) ? armed.with(armed.note(), armed.repeating(), null) : armed;
        });
    }

    public void disarm(String id) {
        edit(this::whole, id, (alert, now) -> alert.confirmed().switchedOff());
    }

    /** The user has taken notice of it. */
    public void seen(String id) {
        edit(this::get, id, (alert, now) -> alert.unseen() ? alert.confirmed() : null);
    }

    public void allSeen() {
        step(step -> {
            for (Alert alert : List.copyOf(alerts.values())) {
                if (!alert.unseen()) continue;
                alerts.put(alert.id(), alert.confirmed());
                changed(step);
            }
        });
    }

    /** @return what was deleted, for {@link #restore} */
    public Optional<Alert> remove(String idOrKey) {
        Alert[] removed = new Alert[1];
        step(step -> {
            Alert alert = whole(idOrKey);
            if (alert == null) return;
            removed[0] = drop(alert, step);
        });
        return Optional.ofNullable(removed[0]);
    }

    private Alert drop(Alert alert, Step step) {
        late.remove(alert.id());
        asked.remove(alert.id());
        venueRetry.remove(alert.id());
        changed(step);
        return alerts.remove(alert.id());
    }

    /** Takes a deletion back. */
    public void restore(Alert alert) {
        step(step -> {
            if (alerts.containsKey(alert.id())) return;
            alerts.put(alert.id(), alert);
            changed(step);
        });
    }

    private interface Edit {
        /** @return the changed alarm, or null to leave it */
        Alert apply(Alert alert, Instant now);
    }

    private Optional<Alert> edit(Function<String, Alert> which, String id, Edit edit) {
        Alert[] result = new Alert[1];
        step(step -> {
            Alert alert = which.apply(id);
            Instant now = clock.instant();
            Alert changed = alert == null ? null : edit.apply(alert, now);
            if (changed == null) return;
            alerts.put(changed.id(), changed);
            late.remove(changed.id());
            if (!changed.condition().equals(alert.condition()) || !Objects.equals(changed.created(), alert.created())) {
                asked.remove(changed.id());
                look(changed, now, step);
            }
            result[0] = alerts.get(changed.id());
            changed(step);
        });
        return Optional.ofNullable(result[0]);
    }

    // ---- telling ----------------------------------------------------------------------------------------

    /** The list or the state of an alarm has changed; prices alone do not count. */
    public Subscription onChange(Runnable listener) {
        changeListeners.add(listener);
        return () -> changeListeners.remove(listener);
    }

    /** Alarms have gone off; each names in {@link Alert#last} what happened. What was missed comes in one piece. */
    public Subscription onHit(Consumer<List<Alert>> listener) {
        hitListeners.add(listener);
        return () -> hitListeners.remove(listener);
    }

    /** Alarms were set or proposed, by whomever. One that takes the place of another with the same key is not news. */
    public Subscription onAdded(Consumer<List<Alert>> listener) {
        addListeners.add(listener);
        return () -> addListeners.remove(listener);
    }

    /** The connection to the broker was lost or is there again. */
    public void connected(boolean now) {
        step(step -> {
            if (connected == now) return;
            connected = now;
            step.changed = true;
            if (!now) return;
            for (AlertFeed feed : feeds.values()) {
                reopen(feed, step);
                // What failed before may have failed for want of a connection.
                feed.loadFailures = 0;
                feed.loadRetry = Instant.EPOCH;
            }
            // Some sources tell more, or anything at all, once the user has logged in; each keeps a pace of its own.
            for (Poll poll : polls.values()) poll.next = Instant.EPOCH;
        });
        if (now) tick();
    }

    /** A source has learnt of something by itself; each with its time, one without counts as known before. */
    public void happened(List<Happening> happenings) {
        happenings.stream().collect(Collectors.groupingBy(Happening::source)).forEach(this::answered);
    }

    /** All that a source which tells by itself has heard by now, be it nothing: up to here its alarms are watched. */
    public void answered(String source, List<Happening> found) {
        step(step -> {
            Instant now = clock.instant();
            for (Alert alert : List.copyOf(alerts.values())) {
                if (alert.armed(now) && waitsFor(alert, source)) look(alert, now, found, step);
            }
        });
    }

    /** Up to when a source has told all of its alarms what it knew, as {@link Alert#watchedUntil}; empty while none waits for it. */
    public Optional<Instant> answeredUntil(String source) {
        Instant now = clock.instant();
        synchronized (lock) {
            return alerts.values().stream().filter(alert -> alert.armed(now) && waitsFor(alert, source)).map(Alert::watchedUntil).min(Comparator.naturalOrder());
        }
    }

    // ---- watching ---------------------------------------------------------------------------------------

    /** One round: opens and closes subscriptions, loads candles, asks sources, ends what has expired. */
    public void tick() {
        step(step -> {
            if (!started) return;
            Instant now = clock.instant();
            boolean nextMinute = now.getEpochSecond() / 60 != minute;
            minute = now.getEpochSecond() / 60;
            for (AlertFeed feed : feeds.values()) {
                feed.bars.values().forEach(bars -> bars.until(now));
                if (connected && feed.still(now)) {
                    feed.asking = true;
                    feed.asked = now;
                    step.jobs.add(() -> newest(feed));
                }
            }
            for (Alert alert : List.copyOf(alerts.values())) round(alert, now, nextMinute, step);
            catchUp(now, step);
            ask(now, step);
            if (Duration.between(saved, now).compareTo(SAVE_WATCH) >= 0 && alerts.values().stream().anyMatch(Alert::on)) unsaved = true;
        });
    }

    /** Asks an open venue that says nothing by another way, so that an old answer does not silence its alarms. */
    private void newest(AlertFeed feed) {
        Optional<MarketDataSnapshot.Quote> trade;
        try {
            trade = market.newest(feed.listing);
        } catch (RuntimeException unavailable) {
            trade = Optional.empty();
        }
        MarketDataSnapshot.Quote found = trade.orElse(null);
        step(step -> {
            feed.asking = false;
            Instant now = clock.instant();
            if (found != null && feeds.get(key(feed.listing)) == feed && feed.trade(found, now)) lookAll(feed, now, step);
        });
    }

    private void round(Alert alert, Instant now, boolean nextMinute, Step step) {
        AlertCondition real = kinds.renewed(alert.condition());
        if (real != alert.condition()) alerts.put(alert.id(), alert = alert.with(real));
        if (!alert.on() || alert.proposed()) {
            if (alert.proposed() && alert.expired(now)) {
                alerts.remove(alert.id());
                changed(step);
            }
            return;
        }
        if (gap(alert, now)) return;
        if (alert.expired(now)) {
            alerts.put(alert.id(), alert.switchedOff());
            changed(step);
            return;
        }
        AlertFeed feed = feedOf(alert);
        if (needsPrice(alert) ? connected && feed != null && feed.alive() : !reported(alert)) alerts.put(alert.id(), alert = alert.watched(now));
        boolean candles = feed != null && feed.spot != null && !AlertHistory.periods(alert).isEmpty() && calm(alert, now);
        if (candles || nextMinute && alert.condition().needs().contains(AlertNeed.TIME)) look(alert, now, step);
    }

    /** Time has passed that nobody watched for this alarm. */
    private static boolean gap(Alert alert, Instant now) {
        if (!needsPrice(alert)) return false;
        Instant end = alert.until() != null && alert.until().isBefore(now) ? alert.until() : now;
        return Duration.between(alert.watchedUntil(), end).compareTo(GAP) > 0;
    }

    private static boolean needsPrice(Alert alert) {
        return alert.condition().needs().contains(AlertNeed.PRICE);
    }

    private static boolean waitsFor(Alert alert, String source) {
        return alert.condition().needs().contains(AlertNeed.happenings(source));
    }

    private boolean calm(Alert alert, Instant now) {
        Asked last = asked.get(alert.id());
        return last == null || Duration.between(last.time(), now).compareTo(CALM) >= 0 || System.nanoTime() - last.nanos() >= CALM.toNanos();
    }

    private void quote(AlertFeed feed, int connection, MarketDataSnapshot snapshot) {
        Spot.of(snapshot).ifPresent(spot -> step(step -> {
            step.quote = true;
            if (feeds.get(key(feed.listing)) != feed || feed.connection != connection) return;
            Instant now = clock.instant();
            boolean first = feed.spot == null;
            feed.quote(spot, now);
            if (first) step.changed = true;
            lookAll(feed, now, step);
        }));
    }

    private void lookAll(AlertFeed feed, Instant now, Step step) {
        for (Alert alert : List.copyOf(alerts.values())) {
            if (!alert.armed(now) || feedOf(alert) != feed || gap(alert, now)) continue;
            if (AlertHistory.periods(alert).isEmpty() || calm(alert, now)) look(alert, now, step);
        }
    }

    /**
     * A look at the prices and the clock. What waits for reports only learns the price it was set at: it is asked when its
     * source has answered, or everything that source knew before would seem to be new.
     */
    private void look(Alert alert, Instant now, Step step) {
        if (!reported(alert)) look(alert, now, List.of(), step);
        else if (alert.armed(now)) alerts.put(alert.id(), priced(alert));
    }

    /** With the price it was set at, as soon as there is one. */
    private Alert priced(Alert alert) {
        AlertFeed feed = alert.createdPrice() != null ? null : feedOf(alert);
        return feed == null || feed.spot == null ? alert : alert.setAt(feed.spot.price());
    }

    /**
     * Asks the condition; the one place where an alarm goes off while it is being watched.
     *
     * @param happened the answer of its source, for one that waits for reports
     */
    private void look(Alert alert, Instant now, List<Happening> happened, Step step) {
        if (!alert.armed(now)) return;
        AlertFeed feed = feedOf(alert);
        Alert before = alert;
        alert = priced(alert);
        if (reported(alert)) alert = alert.watched(now);
        Finding finding;
        try {
            alert = begun(alert, feed, now);
            finding = alert.condition().check(moment(alert, feed, now, happened));
        } catch (RuntimeException broken) {
            LOG.log(System.Logger.Level.WARNING, "Alarm " + alert.condition().kind() + " nicht prüfbar", broken);
            return;
        }
        if (feed != null && feed.spot != null) asked.put(alert.id(), new Asked(now, System.nanoTime()));
        if (finding.hit().isPresent()) {
            Finding.Hit hit = finding.hit().get();
            boolean past = needsPrice(alert) ? late.contains(alert.id()) : before(alert, hit.time(), now);
            // The price of today says nothing about something that was reported days ago.
            alert = alert.hit(AlertHit.of(past && reported(alert) ? hit.at((BigDecimal) null) : hit, now, past), finding.memory());
            step.hits.add(alert);
            passOn(alert);
            changed(step);
        } else {
            alert = alert.with(finding.memory());
        }
        if (feed != null && feed.spot != null) late.remove(alert.id());
        if (alert != before) alerts.put(alert.id(), alert);
    }

    /**
     * The candles may come only after the price has begun to run. An alarm that could judge nothing so far begins with the
     * price it was set at, or what it waits for would count as having been there from the start.
     */
    private Alert begun(Alert alert, AlertFeed feed, Instant now) {
        if (alert.createdPrice() == null || feed == null || feed.spot == null || !alert.memory().equals(AlertMemory.EMPTY) || !feed.has(alert)
                || AlertHistory.periods(alert).isEmpty() || alert.createdPrice().compareTo(feed.spot.price()) == 0) return alert;
        Map<AggregationPeriod, Bars> then = new EnumMap<>(AggregationPeriod.class);
        feed.bars.forEach((period, bars) -> then.put(period, bars.at(now, alert.createdPrice())));
        Finding set = alert.condition().check(new Moment(now, feed.calendar.zone(), alert, Optional.of(feed.spot.at(alert.createdPrice())), then, List.of()));
        return set.hit().isPresent() ? alert : alert.with(set.memory());
    }

    /** An alarm for a whole list says which of its securities reported last. */
    private void passOn(Alert part) {
        Alert whole = part.partOf().isEmpty() ? null : alerts.get(part.partOf());
        AlertHit hit = part.last();
        if (whole == null || whole.last() != null && whole.last().time().isAfter(hit.time())) return;
        alerts.put(whole.id(), whole.reported(new AlertHit(hit.time(), null, part.headline(), hit.sentence(), hit.detail(), hit.missed(), true)));
    }

    /**
     * Whether something without a price happened while nobody watched. Sources are asked only every few minutes, so
     * a headline is late by nature; it was missed when it is older than this run of the program.
     */
    private boolean before(Alert alert, Instant when, Instant now) {
        if (when == null) return false;
        return reported(alert) ? when.isBefore(begun) : Duration.between(when, now).compareTo(GAP) > 0;
    }

    private static boolean reported(Alert alert) {
        return alert.condition().needs().stream().anyMatch(AlertNeed.Happenings.class::isInstance);
    }

    /** Prices count by the days of their venue, dates and reports by those of the user. */
    private Moment moment(Alert alert, AlertFeed feed, Instant now, List<Happening> happened) {
        ZoneId zone = !needsPrice(alert) ? clock.getZone() : feed == null ? VenueCalendars.BERLIN : feed.calendar.zone();
        return new Moment(now, zone, alert,
                feed == null ? Optional.empty() : Optional.ofNullable(feed.spot), feed == null ? Map.of() : feed.bars, happened);
    }

    private AlertFeed feedOf(Alert alert) {
        Listing listing = alert.condition().follows(alert);
        return listing == null ? null : feeds.get(key(listing));
    }

    private static String key(Listing listing) {
        return listing.id().value();
    }

    // ---- prices -----------------------------------------------------------------------------------------

    /** Sets the alarms of the securities that have come to a list one is for, and takes away those of the ones that left it. */
    private void followLists(Instant now, Step step) {
        List<Alert> wholes = new ArrayList<>();
        Map<String, List<Alert>> parts = new HashMap<>();
        for (Alert alert : alerts.values()) {
            if (ListMembers.whole(alert)) wholes.add(alert);
            else if (!alert.partOf().isEmpty()) parts.computeIfAbsent(alert.partOf(), id -> new ArrayList<>()).add(alert);
        }
        for (Alert kept : wholes) {
            AlertLists.Listed list = lists.find(ListMembers.list(kept)).orElse(null);
            Alert whole = ListMembers.named(kept, list);
            if (whole != kept) {
                alerts.put(whole.id(), whole);
                changed(step);
            }
            List<Alert> there = parts.remove(whole.id());
            ListMembers.Plan plan = ListMembers.plan(whole, list, there == null ? List.of() : there, part -> part.on() && gap(part, now), now);
            plan.gone().forEach(part -> drop(part, step));
            plan.changed().forEach(part -> alerts.put(part.id(), part));
            plan.joined().forEach(member -> set(ListMembers.request(whole, member), false, now, step));
            if (!plan.changed().isEmpty()) changed(step);
        }
        // Their whole was deleted.
        parts.values().forEach(left -> left.forEach(part -> drop(part, step)));
    }

    /** Opens the subscriptions the alarms need and lets go of the others; called after every step. */
    private void arrange(Step step) {
        if (!started) return;
        Instant now = clock.instant();
        followLists(now, step);
        Map<String, Listing> wanted = new HashMap<>();
        for (Alert alert : alerts.values()) {
            boolean watched = alert.on() && (!alert.expired(now) || gap(alert, now));
            // One that has just gone off is still looked at: how does the price stand now?
            if (!watched && !alert.unseen()) continue;
            if (alert.listing() == null && alert.instrument() != null) findVenue(alert, now, step);
            Listing listing = alert.condition().follows(alert);
            if (listing != null) wanted.putIfAbsent(key(listing), listing);
        }
        feeds.entrySet().removeIf(entry -> {
            if (wanted.containsKey(entry.getKey())) return false;
            close(entry.getValue(), step);
            return true;
        });
        wanted.forEach((key, listing) -> {
            AlertFeed feed = feeds.computeIfAbsent(key, id -> new AlertFeed(listing, market.calendar(listing)));
            if (!connected || feed.opening || feed.alive() || feed.failed && feed.retry.isAfter(now)) return;
            reopen(feed, step);
        });
        if (!connected) return;
        for (AlertFeed feed : feeds.values()) {
            if (busy()) return;
            load(feed, now, step);
        }
    }

    /** Whoever has to wait gets its turn when one of the others has its candles. */
    private boolean busy() {
        return feeds.values().stream().filter(feed -> feed.loading).count() >= LOADING;
    }

    private void close(AlertFeed feed, Step step) {
        feed.connection++;
        feed.opening = false;
        Subscription old = feed.subscription;
        feed.subscription = null;
        if (old != null) step.jobs.add(() -> closeQuietly(old));
    }

    private static void closeQuietly(Subscription subscription) {
        try {
            subscription.close();
        } catch (RuntimeException ignored) {
            // What still comes through it is ignored by its number.
        }
    }

    private void reopen(AlertFeed feed, Step step) {
        close(feed, step);
        feed.opening = true;
        int connection = feed.connection;
        step.jobs.add(() -> open(feed, connection));
    }

    private void open(AlertFeed feed, int connection) {
        Subscription opened;
        try {
            opened = market.quotes(feed.listing, snapshot -> quote(feed, connection, snapshot), failure -> failed(feed, connection));
        } catch (RuntimeException failure) {
            failed(feed, connection);
            return;
        }
        boolean[] kept = new boolean[1];
        step(step -> {
            if (feed.connection != connection || feeds.get(key(feed.listing)) != feed) return;
            kept[0] = true;
            feed.subscription = opened;
            feed.opening = false;
            feed.opened = clock.instant();
            // Whether it is worth anything shows with the first price; until then the next failure waits longer.
            feed.failed = false;
        });
        if (!kept[0]) closeQuietly(opened);
    }

    private void failed(AlertFeed feed, int connection) {
        step(step -> {
            if (feed.connection != connection) return;
            close(feed, step);
            feed.failed(clock.instant());
            step.changed = true;
        });
    }

    private void findVenue(Alert alert, Instant now, Step step) {
        String id = alert.id();
        if (!connected || venueRetry.getOrDefault(id, Instant.EPOCH).isAfter(now) || !venueSearch.add(id)) return;
        step.jobs.add(() -> {
            Optional<Listing> found;
            try {
                found = market.venue(alert.instrument());
            } catch (RuntimeException unavailable) {
                found = Optional.empty();
            }
            Listing venue = found.orElse(null);
            step(next -> {
                venueSearch.remove(id);
                Alert current = alerts.get(id);
                if (current == null || current.listing() != null) return;
                if (venue == null) {
                    venueRetry.put(id, clock.instant().plusSeconds(60));
                    return;
                }
                venueRetry.remove(id);
                Alert placed = current.at(venue);
                alerts.put(id, placed);
                // Others may watch this venue already: the alarm begins with the price known there, not with the next one.
                Instant then = clock.instant();
                if (!gap(placed, then)) look(placed, then, next);
                changed(next);
            });
        });
    }

    // ---- candles and the missed time --------------------------------------------------------------------

    /** Loads the candles the conditions on this venue look at, where they are missing or old. */
    private void load(AlertFeed feed, Instant now, Step step) {
        if (feed.loading || feed.loadRetry.isAfter(now)) return;
        Map<AggregationPeriod, Integer> due = new EnumMap<>(AggregationPeriod.class);
        for (Alert alert : alerts.values()) {
            if (!alert.on() || feedOf(alert) != feed || gap(alert, now)) continue;
            AlertHistory.periods(alert).forEach((period, count) -> {
                if (feed.due(period, count, now)) due.merge(period, count, Math::max);
            });
        }
        if (due.isEmpty()) return;
        feed.loading = true;
        AlertHistory history = history(feed);
        step.jobs.add(() -> {
            Map<AggregationPeriod, List<Candle>> loaded = new EnumMap<>(AggregationPeriod.class);
            boolean failed = false;
            for (Map.Entry<AggregationPeriod, Integer> need : due.entrySet()) {
                try {
                    loaded.put(need.getKey(), history.candles(need.getKey(), need.getValue(), now));
                } catch (RuntimeException unavailable) {
                    failed = true;
                }
            }
            boolean incomplete = failed;
            step(next -> {
                feed.loading = false;
                Instant then = clock.instant();
                loaded.forEach((period, candles) -> feed.candles(period, candles, due.get(period), then));
                if (incomplete) feed.loadFailed(then);
                feed.historyMissing = incomplete;
                if (feeds.get(key(feed.listing)) != feed) return;
                for (Alert alert : List.copyOf(alerts.values())) {
                    if (alert.armed(then) && feedOf(alert) == feed && !gap(alert, then) && !AlertHistory.periods(alert).isEmpty()) look(alert, then, next);
                }
            });
        });
    }

    private AlertHistory history(AlertFeed feed) {
        return new AlertHistory(market, feed.listing, feed.calendar);
    }

    /** Makes up for the time nobody watched, venue by venue; what went off then is told in one piece at the end. */
    private void catchUp(Instant now, Step step) {
        if (connected) {
            for (AlertFeed feed : feeds.values()) {
                if (busy()) break;
                if (feed.loading || feed.loadRetry.isAfter(now)) continue;
                List<Alert> waiting = missing(feed, now);
                if (waiting.isEmpty()) continue;
                feed.loading = true;
                step.jobs.add(() -> replay(feed, waiting, now));
            }
        }
        tellMissed(now, step);
    }

    private List<Alert> missing(AlertFeed feed, Instant now) {
        return alerts.values().stream().filter(alert -> alert.on() && !alert.proposed() && gap(alert, now) && feedOf(alert) == feed).toList();
    }

    /** Waits for the venues that are being looked at, but not for one that has failed and is asked again later. */
    private void tellMissed(Instant now, Step step) {
        if (missed.isEmpty()) return;
        for (AlertFeed feed : feeds.values()) {
            if (feed.loading || connected && !feed.loadRetry.isAfter(now) && !missing(feed, now).isEmpty()) return;
        }
        step.hits.addAll(missed);
        missed.clear();
    }

    private void replay(AlertFeed feed, List<Alert> waiting, Instant now) {
        AlertHistory.Missed found = null;
        try {
            found = history(feed).missed(waiting, now);
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.INFO, "Der Kursverlauf der verpassten Zeit fehlt: " + unavailable.getMessage());
        }
        AlertHistory.Missed result = found;
        step(step -> {
            feed.loading = false;
            Instant then = clock.instant();
            if (result == null && feed.loadFailures + 1 < ATTEMPTS) {
                feed.loadFailed(then);
                catchUp(then, step);
                return;
            }
            feed.loadFailures = 0;
            feed.loadRetry = Instant.EPOCH;
            Map<String, AlertReplay.Result> byId = new HashMap<>();
            if (result != null) {
                result.loaded().forEach((period, candles) -> feed.candles(period, candles, result.counts().get(period), then));
                for (AlertReplay.Result one : result.results()) byId.put(one.alert().id(), one);
            }
            for (Alert asked : waiting) {
                // Changed in the meantime: the next round looks at it again.
                if (alerts.get(asked.id()) != asked) continue;
                AlertReplay.Result one = byId.get(asked.id());
                alerts.put(asked.id(), one == null ? asked.watched(now) : counted(one));
                if (one == null) late.add(asked.id());
                else if (!one.hits().isEmpty()) {
                    missed.add(alerts.get(asked.id()));
                    passOn(missed.getLast());
                }
            }
            changed(step);
            if (feed.spot != null) lookAll(feed, then, step);
            catchUp(then, step);
        });
    }

    /** An alarm for every time tells the last one and how many there were. */
    private static Alert counted(AlertReplay.Result result) {
        int count = result.hits().size();
        if (count < 2) return result.alert();
        AlertHit last = result.alert().last();
        String times = "insgesamt " + count + "-mal";
        Alert alert = result.alert();
        return alert.hit(new AlertHit(last.time(), last.price(), last.headline(), last.sentence(),
                last.detail().isEmpty() ? times : last.detail() + ", " + times, true, false), alert.memory());
    }

    // ---- sources ----------------------------------------------------------------------------------------

    private void ask(Instant now, Step step) {
        for (Poll poll : polls.values()) {
            List<Alert> waiting = alerts.values().stream().filter(alert -> alert.armed(now) && waitsFor(alert, poll.source.name())).toList();
            if (waiting.isEmpty()) {
                poll.known = Set.of();
                poll.failed = false;
                continue;
            }
            Set<String> ids = new HashSet<>();
            for (Alert alert : waiting) ids.add(alert.id() + alert.created());
            if (poll.running || poll.next.isAfter(now) && poll.known.containsAll(ids)) continue;
            poll.running = true;
            poll.known = ids;
            poll.next = now.plus(poll.source.every());
            step.jobs.add(() -> read(poll, waiting));
        }
    }

    private void read(Poll poll, List<Alert> waiting) {
        List<Happening> found = null;
        try {
            found = List.copyOf(poll.source.read(waiting));
        } catch (RuntimeException unavailable) {
            LOG.log(System.Logger.Level.INFO, "Alarmquelle " + poll.source.name() + " antwortet nicht: " + unavailable.getMessage());
        }
        List<Happening> happenings = found;
        step(step -> {
            poll.running = false;
            poll.failed = happenings == null;
            if (happenings == null) return;
            Instant now = clock.instant();
            for (Alert asked : waiting) {
                Alert alert = alerts.get(asked.id());
                // Also with nothing new: the first look tells what was there before the alarm. Without an answer it is none.
                if (alert != null && alert.armed(now) && waitsFor(alert, poll.source.name()) && poll.source.missing(alert).isEmpty()) look(alert, now, happenings, step);
            }
        });
    }

    // ---- how it stands ----------------------------------------------------------------------------------

    private AlertView view(Alert alert, Instant now) {
        AlertFeed feed = feedOf(alert);
        Moment moment = moment(alert, feed, now, List.of());
        String waiting = alert.armed(now) ? waiting(alert, feed, now) : "";
        AlertView.State state = state(alert, waiting, now);
        BigDecimal mark = null;
        Distance distance = null;
        boolean beyond = false;
        try {
            mark = alert.condition().mark(moment).orElse(null);
            distance = alert.on() ? alert.condition().distance(moment).orElse(null) : null;
            beyond = alert.on() && !alert.condition().already(moment).isEmpty();
        } catch (RuntimeException broken) {
            LOG.log(System.Logger.Level.DEBUG, "Abstand nicht bestimmbar", broken);
        }
        return new AlertView(alert, state, waiting, moment.price().orElse(null), mark, distance, beyond, alert.condition().follows(alert));
    }

    private static AlertView.State state(Alert alert, String waiting, Instant now) {
        if (alert.unseen()) return AlertView.State.FRESH;
        if (alert.proposed()) return AlertView.State.PROPOSED;
        if (alert.on()) return alert.expired(now) ? AlertView.State.EXPIRED : waiting.isEmpty() ? AlertView.State.ARMED : AlertView.State.WAITING;
        // One for a whole list tells what its securities have reported; it is never done with that itself.
        if (!alert.repeating() && !ListMembers.whole(alert) && alert.last() != null && !alert.last().time().isBefore(alert.created())) return AlertView.State.DONE;
        return alert.expired(now) ? AlertView.State.EXPIRED : AlertView.State.OFF;
    }

    /** Why it cannot watch now, in the user's words. */
    private String waiting(Alert alert, AlertFeed feed, Instant now) {
        if (alert.condition() instanceof UnknownCondition unknown) return unknown.reason();
        for (Poll poll : polls.values()) {
            if (waitsFor(alert, poll.source.name())) return poll.failed ? "Quelle antwortet nicht" : poll.source.missing(alert);
        }
        if (!needsPrice(alert)) return missing(alert, feed, now);
        String missing = alert.condition().missing(alert);
        if (!connected) return "Verbindung getrennt";
        if (alert.listing() == null && alert.instrument() != null) return "Handelsplatz wird gesucht";
        if (!missing.isEmpty()) return missing;
        if (feed == null) return "Kurs wird gesucht";
        if (gap(alert, now)) return "prüft, was inzwischen war";
        if (feed.failed) return "kein Kurs von " + feed.listing.venue();
        if (feed.spot == null) return "noch kein Kurs";
        if (feed.closed(now)) return "Handelsplatz geschlossen";
        if (feed.historyMissing && !AlertHistory.periods(alert).isEmpty()) return "Kursverlauf fehlt";
        String said = missing(alert, feed, now);
        return said.isEmpty() && !feed.has(alert) && !judges(alert, moment(alert, feed, now, List.of())) ? AlertView.LOADING : said;
    }

    /** Some conditions know their mark without the candles as well, e.g. where the venue names the last close. */
    private static boolean judges(Alert alert, Moment moment) {
        try {
            return alert.condition().mark(moment).isPresent() || alert.condition().distance(moment).isPresent();
        } catch (RuntimeException broken) {
            return false;
        }
    }

    private String missing(Alert alert, AlertFeed feed, Instant now) {
        try {
            return alert.condition().missing(moment(alert, feed, now, List.of()));
        } catch (RuntimeException broken) {
            return "Kursverlauf unlesbar";
        }
    }

    // ---- keeping ----------------------------------------------------------------------------------------

    private void changed(Step step) {
        step.changed = true;
        unsaved = true;
    }

    private void save(Instant now, Step step) {
        if (saving) return;
        saving = true;
        saved = now;
        step.jobs.add(() -> {
            write();
            synchronized (lock) {
                saving = false;
            }
        });
    }

    /** Whoever writes last writes what counts then: the alarms are taken only once it is their turn. */
    private void write() {
        synchronized (writing) {
            List<AlertStore.Stored> all;
            synchronized (lock) {
                unsaved = false;
                all = alerts.values().stream().map(AlertStore.Stored::of).toList();
            }
            try {
                store.save(all);
            } catch (RuntimeException unwritable) {
                LOG.log(System.Logger.Level.WARNING, "Die Alarme ließen sich nicht speichern.", unwritable);
            }
        }
    }

    private void step(Consumer<Step> work) {
        Step step = new Step();
        synchronized (lock) {
            if (closed) return;
            work.accept(step);
            if (!step.quote) {
                judged.clear();
                arrange(step);
            }
            if (unsaved && started) save(clock.instant(), step);
        }
        // Told before anything that follows from it begins: an alarm is set before it goes off, however fast that is.
        tell(addListeners, step.added);
        tell(hitListeners, step.hits);
        if (step.changed) changeListeners.forEach(AlertDesk::run);
        for (Runnable job : step.jobs) execute(job);
    }

    private void execute(Runnable job) {
        try {
            worker.execute(job);
        } catch (RejectedExecutionException shuttingDown) {
            LOG.log(System.Logger.Level.DEBUG, "Der Alarmdienst endet.");
        }
    }

    private static void tell(List<Consumer<List<Alert>>> listeners, List<Alert> told) {
        if (told.isEmpty()) return;
        List<Alert> all = List.copyOf(told);
        for (Consumer<List<Alert>> listener : listeners) run(() -> listener.accept(all));
    }

    /** One listener that fails must not keep it from the others. */
    private static void run(Runnable listener) {
        try {
            listener.run();
        } catch (RuntimeException failure) {
            LOG.log(System.Logger.Level.WARNING, "Alarm nicht weitergegeben", failure);
        }
    }

    /** Lets go of all prices and writes down up to when was watched. */
    @Override public void close() {
        listening.close();
        List<Subscription> open = new ArrayList<>();
        synchronized (lock) {
            if (closed) return;
            closed = true;
            for (AlertFeed feed : feeds.values()) {
                feed.connection++;
                if (feed.subscription != null) open.add(feed.subscription);
            }
            feeds.clear();
        }
        open.forEach(AlertDesk::closeQuietly);
        if (started) write();
    }
}
