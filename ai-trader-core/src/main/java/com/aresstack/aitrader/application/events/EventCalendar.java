package com.aresstack.aitrader.application.events;

import com.aresstack.aitrader.application.briefing.BriefingText;
import com.aresstack.aitrader.domain.events.EventDetails;
import com.aresstack.aitrader.domain.events.EventKind;
import com.aresstack.aitrader.domain.events.EventSource;
import com.aresstack.aitrader.domain.events.EventStatus;
import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.EventTiming;
import com.aresstack.aitrader.domain.events.MarketEvent;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Stream;

/**
 * The shared event calendar: report dates, ex-dividend and payment days, economic figures. Every
 * source records what it observed; the calendar joins observations of the same event, keeps how
 * dates moved and answers what is known now. The screener's report column and the calendar view
 * read the same events.
 *
 * <p>Sources are ranked; the first ranked source that knows a date decides it. A lower ranked source
 * may add a missing market phase for the same day. Different days for the same event are shown as a
 * conflict, never silently resolved beyond the ranking.
 */
public final class EventCalendar {
    /** Two sources naming report days this close together mean the same report. */
    static final int SAME_EVENT_DAYS = 14;
    /** The same source moving a pending report by up to this many days is a postponement, not the next quarter. */
    static final int RESCHEDULE_DAYS = 60;
    /** Reports older than this are dropped when the calendar is loaded. */
    static final int KEEP_DAYS = 400;
    /** Everything else goes after a quarter and a bit: the last release of a figure and the last ex-day stay known. */
    static final int KEEP_OTHER_DAYS = 130;

    /** One observation as the journal keeps it. What a source tells about the company itself is updated in place. */
    private static final class Noted {
        MarketEvent event;

        Noted(MarketEvent event) {
            this.event = event;
        }
    }

    private final Clock clock;
    private final EventStore store;
    private final List<Tracked> tracked = new ArrayList<>();
    /** The same events by whom they belong to, so a season with thousands of reports is still joined at once. */
    private final Map<String, List<Tracked>> bySubject = new HashMap<>();
    private final List<Noted> journal = new ArrayList<>();
    /** Something is known that the store does not hold yet. */
    private boolean unsaved;
    /** Something was learnt that is no change of a date, e.g. the result of a report. */
    private boolean learnt;
    private final Object writing = new Object();
    private final List<EventCoverage> coverage = new ArrayList<>();
    private final Map<String, SourceState> sourceStates = new LinkedHashMap<>();
    private volatile java.util.function.Function<String, Optional<String>> tickerOfIsin = isin -> Optional.empty();
    private final List<EventCalendarSource> sources = new CopyOnWriteArrayList<>();
    private final Map<String, Supplier<Set<String>>> groups = new LinkedHashMap<>();
    private final List<Consumer<List<EventChange>>> listeners = new CopyOnWriteArrayList<>();
    private volatile List<String> priority = List.of("comdirect");
    private int nextId = 1;

    public EventCalendar(Clock clock, EventStore store) {
        this.clock = java.util.Objects.requireNonNull(clock, "clock");
        this.store = store == null ? EventStore.none() : store;
        EventStore.Data data;
        try {
            data = this.store.load();
        } catch (RuntimeException failure) {
            data = EventStore.Data.empty();
        }
        LocalDate today = LocalDate.now(clock);
        for (MarketEvent event : data.observations()) {
            LocalDate oldest = today.minusDays(event.kind().earnings() ? KEEP_DAYS : KEEP_OTHER_DAYS);
            if (event.timing().dated() && event.timing().date().isBefore(oldest)) continue;
            apply(event);
        }
        coverage.addAll(data.coverage().stream().filter(entry -> !entry.to().isBefore(today.minusDays(KEEP_DAYS))).toList());
        unsaved = false;
    }

    /** A calendar that keeps nothing between runs. */
    public EventCalendar(Clock clock) {
        this(clock, EventStore.none());
    }

    public Clock clock() {
        return clock;
    }

    /**
     * Source names in the order they decide a date, first wins; sources not named come after, in the
     * order they first delivered. Changeable at any time. Where another source now decides a date, the
     * event gets a new revision and listeners hear of it like of any other change of date.
     */
    public List<EventChange> setSourcePriority(List<String> names) {
        List<EventChange> changes = new ArrayList<>();
        synchronized (this) {
            List<CalendarEntry> before = tracked.stream().map(Tracked::entry).toList();
            priority = names == null ? List.of() : List.copyOf(names);
            tracked.forEach(Tracked::changed);
            Instant now = clock.instant();
            for (int index = 0; index < tracked.size(); index++) {
                Tracked item = tracked.get(index);
                EventTiming old = before.get(index).timing();
                CalendarEntry after = item.entry();
                if (old.sameMoment(after.timing())) continue;
                boolean moved = old.dated() && (!old.date().equals(after.timing().date())
                        || (old.exactTime() != null && !old.exactTime().equals(after.timing().exactTime())));
                item.revise(old);
                EventChange change = new EventChange(item.id, item.revision,
                        !old.dated() ? EventChange.Type.ADDED : moved ? EventChange.Type.RESCHEDULED : EventChange.Type.REFINED,
                        item.kind, item.subject, old, after.timing(), now, after.source().name());
                item.changes.add(change);
                changes.add(change);
            }
        }
        deliver(changes);
        return changes;
    }

    public List<String> sourcePriority() {
        return priority;
    }

    /**
     * Takes observations of any source. Returns the changes they caused in what the calendar holds;
     * recording the same observation again changes nothing.
     */
    public List<EventChange> record(Collection<MarketEvent> observations) {
        return record(observations, List.of());
    }

    public List<EventChange> record(Collection<MarketEvent> observations, Collection<EventCoverage> covered) {
        return record(observations, covered, List.of());
    }

    /** @param gaps what a source can no longer answer for: its earlier claims on these days are dropped */
    private List<EventChange> record(Collection<MarketEvent> observations, Collection<EventCoverage> covered, Collection<EventCoverage> gaps) {
        List<EventChange> changes = new ArrayList<>();
        boolean news;
        synchronized (this) {
            learnt = false;
            Set<Tracked> named = new HashSet<>();
            for (MarketEvent event : observations) {
                if (event == null) continue;
                apply(event).ifPresent(changes::add);
                find(event).ifPresent(named::add);
            }
            for (EventCoverage gap : gaps) unsaved |= coverage.removeIf(gap::meets);
            if (covered != null) {
                for (EventCoverage entry : covered) {
                    // A source that reads the same span again replaces its earlier claim instead of piling up claims.
                    coverage.removeIf(known -> known.source().equals(entry.source()) && known.kinds().equals(entry.kinds())
                            && known.from().equals(entry.from()) && known.to().equals(entry.to()));
                    coverage.add(entry);
                    unsaved = true;
                    withdraw(entry, named);
                }
            }
            news = learnt;
        }
        save();
        if (changes.isEmpty() && news) groupsChanged();
        else deliver(changes);
        return changes;
    }

    /**
     * Writes the journal when something in it changed; reading the same pages again costs nothing. The
     * file is written while nobody waits for the calendar, so a view can read it meanwhile.
     */
    private void save() {
        synchronized (writing) {
            EventStore.Data data;
            synchronized (this) {
                if (!unsaved) return;
                data = new EventStore.Data(journal.stream().map(noted -> noted.event).toList(), coverage);
                unsaved = false;
            }
            try {
                store.save(data);
            } catch (RuntimeException ignored) {
                // The calendar keeps working in memory; the next successful save writes everything.
                synchronized (this) {
                    unsaved = true;
                }
            }
        }
    }

    /**
     * A source that has read a span to its end and no longer lists a date ahead there has moved or
     * cancelled it. This concerns dates told apart by their title: a speech or an auction without a
     * reporting period cannot be recognised on its new day, so its old day would stay for ever.
     */
    private void withdraw(EventCoverage read, Set<Tracked> named) {
        for (Tracked item : tracked) {
            if (!item.kind.titled() || !read.kinds().contains(item.kind) || named.contains(item)) continue;
            MarketEvent own = item.latestOf(read.source());
            if (own == null || own.status() == EventStatus.WITHDRAWN || !own.timing().dated()) continue;
            LocalDate day = own.timing().date();
            boolean ahead = day.isAfter(LocalDate.ofInstant(read.observedAt(), own.timing().marketZone()));
            if (!ahead || day.isBefore(read.from()) || day.isAfter(read.to()) || !own.source().observedAt().isBefore(read.observedAt())) continue;
            item.add(new MarketEvent(own.kind(), own.subject(), own.timing(), EventStatus.WITHDRAWN,
                    new EventSource(own.source().name(), own.source().url(), read.observedAt()), own.period(), own.details()));
        }
    }

    private void deliver(List<EventChange> changes) {
        if (changes.isEmpty()) return;
        List<EventChange> delivered = List.copyOf(changes);
        for (Consumer<List<EventChange>> listener : listeners) {
            try {
                listener.accept(delivered);
            } catch (RuntimeException ignored) {
                // One failing listener must not keep the others from learning about the change.
            }
        }
    }

    /**
     * Called after every record that changed something, with an empty list when no date moved but
     * something else is known now, e.g. a result; the returned handle removes the listener.
     */
    public AutoCloseable onChange(Consumer<List<EventChange>> listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    // --- Sources -------------------------------------------------------------------------------

    /** Adds a provider for {@link #refresh(EventQuery)}. */
    public void addSource(EventCalendarSource source) {
        sources.add(java.util.Objects.requireNonNull(source, "source"));
    }

    public boolean hasSources() {
        return !sources.isEmpty();
    }

    /**
     * Asks every provider. One provider failing or delivering nothing leaves the others and everything
     * read before untouched; its state says what happened.
     */
    public List<SourceState> refresh(EventQuery query) {
        return refresh(query, name -> true);
    }

    /** The same for some of the providers only, chosen by their names. */
    public List<SourceState> refresh(EventQuery query, java.util.function.Predicate<String> wanted) {
        List<SourceState> states = new ArrayList<>();
        for (EventCalendarSource source : sources) {
            String name;
            try {
                name = source.name();
            } catch (RuntimeException failure) {
                name = source.getClass().getSimpleName();
            }
            if (!wanted.test(name)) continue;
            Instant now = clock.instant();
            SourceState before = sourceState(name).orElse(null);
            Instant lastSuccess = before == null ? null : before.lastSuccess();
            SourceState state;
            try {
                EventFeed feed = source.load(query);
                if (feed != null && feed.events().isEmpty() && feed.answered()) {
                    // Nothing new: every page was fresh or the days asked for have no events.
                    record(List.of(), feed.coverage(), feed.gaps());
                    state = new SourceState(name, SourceState.Status.OK, now, now,
                            String.join(" ", feed.warnings()), feed.more());
                } else if (feed == null || feed.events().isEmpty()) {
                    boolean known = knows(name);
                    state = new SourceState(name, known ? SourceState.Status.EMPTY_KEPT : SourceState.Status.EMPTY, now, lastSuccess,
                            known ? "Die Quelle lieferte nichts; der letzte gültige Stand bleibt erhalten." : "Die Quelle lieferte keine Ereignisse.");
                } else {
                    record(feed.events(), feed.coverage(), feed.gaps());
                    if (feed.problem().isEmpty()) {
                        state = new SourceState(name, SourceState.Status.OK, now, now, String.join(" ", feed.warnings()), feed.more());
                    } else {
                        // Part of it arrived: kept, but not counted as a retrieval that went through.
                        state = new SourceState(name, SourceState.Status.INCOMPLETE, now, lastSuccess,
                                ("Abruf unvollständig: " + feed.problem() + " " + String.join(" ", feed.warnings())).strip(), feed.more());
                    }
                }
            } catch (RuntimeException | LinkageError failure) {
                String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
                state = new SourceState(name, SourceState.Status.FAILED, now, lastSuccess, "Abruf fehlgeschlagen: " + reason
                        + (knows(name) ? " Der letzte gültige Stand bleibt erhalten." : ""));
            }
            synchronized (this) {
                sourceStates.put(name, state);
            }
            states.add(state);
        }
        return states;
    }

    /** Notes the outcome of a retrieval a caller did itself, e.g. a table import. */
    public synchronized void note(SourceState state) {
        sourceStates.put(state.name(), state);
    }

    public synchronized List<SourceState> sourceStates() {
        return List.copyOf(sourceStates.values());
    }

    public synchronized Optional<SourceState> sourceState(String name) {
        return Optional.ofNullable(sourceStates.get(name));
    }

    /** How many dates from today on a source names, whoever decides them in the end. */
    public synchronized int ahead(String sourceName) {
        LocalDate today = LocalDate.now(clock);
        return (int) tracked.stream().map(item -> item.latestOf(sourceName)).filter(event -> event != null && event.status() != EventStatus.WITHDRAWN
                && event.timing().dated() && !event.timing().date().isBefore(today)).count();
    }

    private synchronized boolean knows(String sourceName) {
        return journal.stream().anyMatch(noted -> noted.event.source().name().equalsIgnoreCase(sourceName));
    }

    // --- Named subject groups ------------------------------------------------------------------

    /**
     * Registers a named set of symbols or ISINs the view can filter by, e.g. the screener's hits or the
     * underlyings of open positions. The supplier is asked each time, from a worker or the UI thread.
     */
    public synchronized void registerGroup(String name, Supplier<Set<String>> members) {
        groups.put(name, members);
    }

    /**
     * To be called by whoever registered a group once its members changed without the calendar
     * knowing, e.g. an underlying resolved late. Listeners are called with no changes and read anew.
     */
    public void groupsChanged() {
        for (Consumer<List<EventChange>> listener : listeners) {
            try {
                listener.accept(List.of());
            } catch (RuntimeException ignored) {
                // As in deliver: one failing listener does not stop the others.
            }
        }
    }

    public synchronized List<String> groupNames() {
        return List.copyOf(groups.keySet());
    }

    /** Members of a group; empty for an unknown group or when the supplier fails. */
    public Set<String> group(String name) {
        Supplier<Set<String>> members;
        synchronized (this) {
            members = groups.get(name);
        }
        if (members == null) return Set.of();
        try {
            Set<String> result = members.get();
            return result == null ? Set.of() : result;
        } catch (RuntimeException failure) {
            return Set.of();
        }
    }

    // --- Queries -------------------------------------------------------------------------------

    /** Events of the query, by day, within a day by market capitalisation (largest first), then by name. */
    public List<CalendarEntry> entries(EventQuery query) {
        return (query.subjects() == null ? known() : known(query.subjects().stream().map(this::asked).toList()))
                .filter(entry -> query.kinds().contains(entry.kind()))
                .filter(entry -> entry.timing().dated() && !entry.timing().date().isBefore(query.from()) && !entry.timing().date().isAfter(query.to()))
                .filter(entry -> query.industry().isEmpty() || query.industry().equalsIgnoreCase(entry.subject().industry()))
                .sorted(ORDER).toList();
    }

    /** Everything the calendar holds, dated or not, in the order of {@link #entries(EventQuery)}; undated last. */
    public List<CalendarEntry> all() {
        return known().sorted(ORDER).toList();
    }

    /** What stands in the calendar; a date every source took back does not. */
    private synchronized Stream<CalendarEntry> known() {
        return tracked.stream().map(Tracked::entry).filter(entry -> entry.status() != EventStatus.WITHDRAWN).toList().stream();
    }

    /** The same for the subjects asked for only: looked up by their keys, so asking for one company after another stays quick. */
    private synchronized Stream<CalendarEntry> known(List<Asked> asked) {
        Set<Tracked> found = new LinkedHashSet<>();
        for (Asked reader : asked) {
            for (String key : reader.keys()) {
                for (Tracked item : bySubject.getOrDefault(key, List.of())) {
                    if (reader.identifies(item.subject)) found.add(item);
                }
            }
        }
        return found.stream().sorted(Comparator.comparingInt(item -> item.number)).map(Tracked::entry)
                .filter(entry -> entry.status() != EventStatus.WITHDRAWN).toList().stream();
    }

    public synchronized Optional<CalendarEntry> entry(String id) {
        return tracked.stream().filter(item -> item.id.equals(id)).findFirst().map(Tracked::entry);
    }

    /** Every event of one company or country, dated or not. */
    public synchronized List<CalendarEntry> eventsOf(EventSubject subject) {
        return subject == null ? List.of() : same(subject).map(Tracked::entry).filter(entry -> entry.status() != EventStatus.WITHDRAWN)
                .sorted(ORDER).toList();
    }

    /** The events filed under what is known of a subject and really belonging to it, in the order they became known. */
    private Stream<Tracked> same(EventSubject subject) {
        return keys(subject).stream().flatMap(key -> bySubject.getOrDefault(key, List.of()).stream()).distinct()
                .filter(item -> item.subject.sameAs(subject)).sorted(Comparator.comparingInt(item -> item.number));
    }

    /**
     * Report dates of other companies in the same industry, largest first within a day; the subject's
     * own dates are not included. Empty when the subject's industry is not known.
     */
    public synchronized List<CalendarEntry> peerEarnings(EventSubject subject, LocalDate from, LocalDate to) {
        String industry = industryOf(subject);
        if (industry.isEmpty()) return List.of();
        return entries(EventQuery.between(from, to).ofKinds(Set.of(EventKind.EARNINGS_RELEASE)).inIndustry(industry)).stream()
                .filter(entry -> !entry.subject().sameAs(subject)).toList();
    }

    /** The industry the calendar knows for a subject from any of its events; empty when unknown. */
    public synchronized String industryOf(EventSubject subject) {
        if (subject == null) return "";
        if (!subject.industry().isEmpty()) return subject.industry();
        return same(subject).map(item -> item.subject.industry()).filter(text -> !text.isEmpty()).findFirst().orElse("");
    }

    /** Industries of all companies with events, sorted. */
    public synchronized List<String> industries() {
        return tracked.stream().map(item -> item.subject.industry()).filter(text -> !text.isEmpty()).distinct().sorted().toList();
    }

    /**
     * Tells the calendar which ticker an ISIN is known under, so a reader asking by ISIN also finds
     * events a source delivered with a ticker only. The resolver answers only for assignments that
     * are certain (made by hand or by a confirmed link); nothing is guessed here.
     */
    public void setTickerOfIsin(java.util.function.Function<String, Optional<String>> resolver) {
        tickerOfIsin = resolver == null ? isin -> Optional.empty() : resolver;
    }

    /**
     * A symbol or ISIN a reader asks by. It stands for the subjects that carry it themselves and, for an
     * event without ISIN, for the ticker assigned to the ISIN asked for.
     */
    private record Asked(String key, String ticker) {
        boolean identifies(EventSubject subject) {
            if (subject.identifiedBy(key)) return true;
            return !ticker.isEmpty() && subject.isin().isEmpty() && ticker.equalsIgnoreCase(subject.symbol());
        }

        /** Under which keys such subjects are filed, see {@link EventCalendar#keys}. */
        List<String> keys() {
            if (key == null || key.isBlank()) return List.of();
            String text = key.strip().toUpperCase(Locale.ROOT);
            return ticker.isEmpty() ? List.of("isin " + text, "symbol " + text)
                    : List.of("isin " + text, "symbol " + text, "symbol " + ticker.toUpperCase(Locale.ROOT));
        }
    }

    /** Asks for the ticker once, before the events are gone through, and never while the calendar is locked. */
    private Asked asked(String key) {
        String isin = key == null ? "" : key.strip().toUpperCase(Locale.ROOT);
        if (!com.aresstack.aitrader.domain.Isin.valid(isin)) return new Asked(key, "");
        try {
            return new Asked(key, tickerOfIsin.apply(isin).map(String::strip).orElse(""));
        } catch (RuntimeException failure) {
            return new Asked(key, "");
        }
    }

    /** Report dates of the company with this symbol or ISIN as of now. */
    public EarningsOutlook earnings(String symbolOrIsin) {
        return earnings(symbolOrIsin, clock.instant());
    }

    /**
     * Report dates of the company with this symbol or ISIN at a moment. A past date is never returned
     * as the next report.
     */
    public EarningsOutlook earnings(String symbolOrIsin, Instant now) {
        Asked asked = asked(symbolOrIsin);
        List<CalendarEntry> reports = known(List.of(asked)).filter(entry -> entry.kind() == EventKind.EARNINGS_RELEASE).toList();
        Optional<CalendarEntry> next = reports.stream().filter(entry -> entry.when(now) == CalendarEntry.When.TODAY
                || entry.when(now) == CalendarEntry.When.UPCOMING).min(Comparator.comparing(entry -> entry.timing().date()));
        Optional<CalendarEntry> last = reports.stream().filter(entry -> entry.when(now) == CalendarEntry.When.PAST)
                .max(Comparator.comparing(entry -> entry.timing().date()));
        Optional<CalendarEntry> undated = reports.stream().filter(entry -> !entry.timing().dated()).findFirst();
        CalendarEntry.When state = next.map(entry -> entry.when(now)).orElse(last.isPresent() ? CalendarEntry.When.PAST : CalendarEntry.When.UNKNOWN);
        return new EarningsOutlook(state, next, last, undated);
    }

    /** True when some source claims to have covered this kind on this day. */
    public synchronized boolean covered(EventKind kind, LocalDate day) {
        return coverage.stream().anyMatch(entry -> entry.covers(kind, day));
    }

    /**
     * Kinds of the query for which at least one day of its span is not covered by any source. For
     * those, an empty list is no evidence of a day without events.
     */
    public synchronized Set<EventKind> uncovered(EventQuery query) {
        Set<EventKind> missing = java.util.EnumSet.noneOf(EventKind.class);
        for (EventKind kind : query.kinds()) {
            for (LocalDate day = query.from(); !day.isAfter(query.to()); day = day.plusDays(1)) {
                if (!covered(kind, day)) {
                    missing.add(kind);
                    break;
                }
            }
        }
        return missing;
    }

    /** All timing changes recorded so far, oldest first. */
    public synchronized List<EventChange> changes() {
        return tracked.stream().flatMap(item -> item.changes.stream()).sorted(Comparator.comparing(EventChange::knownAt)).toList();
    }

    public synchronized List<EventChange> changesOf(String eventId) {
        return tracked.stream().filter(item -> item.id.equals(eventId)).findFirst().map(item -> List.copyOf(item.changes)).orElse(List.of());
    }

    private static final Comparator<CalendarEntry> ORDER = Comparator
            .comparing((CalendarEntry entry) -> entry.timing().date(), Comparator.nullsLast(Comparator.naturalOrder()))
            .thenComparing(entry -> entry.subject().marketCap(), Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(entry -> entry.subject().display().toLowerCase(Locale.ROOT))
            .thenComparing(entry -> entry.kind().ordinal());

    // --- Joining observations ------------------------------------------------------------------

    private static List<String> keys(EventSubject subject) {
        List<String> keys = new ArrayList<>(2);
        if (!subject.isin().isEmpty()) keys.add("isin " + subject.isin());
        if (!subject.symbol().isEmpty()) keys.add("symbol " + subject.symbol());
        if (keys.isEmpty()) keys.add(subject.named() ? "name " + subject.name().toLowerCase(Locale.ROOT) : "country " + subject.country().toLowerCase(Locale.ROOT));
        return keys;
    }

    /** The event an observation speaks of, the longest known first; empty when it is a new one. */
    private Optional<Tracked> find(MarketEvent event) {
        return keys(event.subject()).stream().flatMap(key -> bySubject.getOrDefault(key, List.of()).stream())
                .filter(item -> item.sameEvent(event)).min(Comparator.comparingInt(item -> item.number));
    }

    /** The source says of the event what it said before; only what it tells about the company may differ. */
    private static boolean sameStatement(MarketEvent known, MarketEvent event) {
        return sameDate(known, event) && known.details().equals(event.details());
    }

    private static boolean sameDate(MarketEvent known, MarketEvent event) {
        return known.timing().sameMoment(event.timing()) && known.timing().rawText().equals(event.timing().rawText()) && known.status() == event.status();
    }

    private Optional<EventChange> apply(MarketEvent event) {
        Tracked target = find(event).orElse(null);
        if (target == null) {
            target = new Tracked(nextId++, event);
            tracked.add(target);
            if (!event.timing().dated()) return Optional.empty();
            EventChange added = new EventChange(target.id, 0, EventChange.Type.ADDED, event.kind(), target.subject, null,
                    event.timing(), event.source().observedAt(), event.source().name());
            target.changes.add(added);
            return Optional.of(added);
        }
        MarketEvent known = target.latestOf(event.source().name());
        // An older reading arriving late (a replayed import, answers out of order) must not undo what the source said since.
        if (known != null && event.source().observedAt().isBefore(known.source().observedAt())) return Optional.empty();
        if (known != null && sameStatement(known, event)) {
            // The market value moves every day; that is no new observation of the event.
            target.describe(event.source().name(), event.subject());
            return Optional.empty();
        }
        CalendarEntry before = target.entry();
        if (known != null && known.timing().dated() && event.timing().dated() && !known.timing().date().equals(event.timing().date())) {
            target.postponed = true;
        }
        target.add(event);
        CalendarEntry after = target.entry();
        if (before.timing().sameMoment(after.timing())) return Optional.empty();
        boolean moved = before.timing().dated() && (!before.timing().date().equals(after.timing().date())
                || (before.timing().exactTime() != null && !before.timing().exactTime().equals(after.timing().exactTime())));
        EventChange.Type type = !before.timing().dated() ? EventChange.Type.ADDED : moved ? EventChange.Type.RESCHEDULED : EventChange.Type.REFINED;
        target.revise(before.timing());
        EventChange change = new EventChange(target.id, target.revision, type, target.kind, target.subject, before.timing(),
                after.timing(), event.source().observedAt(), event.source().name());
        target.changes.add(change);
        return Optional.of(change);
    }

    private int rank(String sourceName) {
        List<String> order = priority;
        for (int index = 0; index < order.size(); index++) {
            if (order.get(index).equalsIgnoreCase(sourceName)) return index;
        }
        return Integer.MAX_VALUE;
    }

    /** All observations of one event, latest per source last. */
    private final class Tracked {
        final int number;
        final String id;
        final EventKind kind;
        EventSubject subject;
        private final List<Noted> observations = new ArrayList<>();
        final List<EventChange> changes = new ArrayList<>();
        int revision;
        private EventTiming previous;
        /** A source moved its own date for this event. */
        boolean postponed;
        /** What the observations add up to; worked out again only after one of them changed. */
        private List<MarketEvent> current;
        private CalendarEntry entry;

        Tracked(int number, MarketEvent first) {
            this.number = number;
            this.id = "E" + number;
            this.kind = first.kind();
            this.subject = first.subject();
            keys(subject).forEach(key -> bySubject.computeIfAbsent(key, unused -> new ArrayList<>()).add(this));
            note(first);
        }

        void changed() {
            current = null;
            entry = null;
        }

        private void note(MarketEvent event) {
            Noted noted = new Noted(event);
            observations.add(noted);
            journal.add(noted);
            unsaved = true;
            learnt = true;
            changed();
        }

        void add(MarketEvent event) {
            List<Noted> own = observations.stream().filter(noted -> noted.event.source().name().equalsIgnoreCase(event.source().name())).toList();
            // Expectations of thousands of companies change every day. For a date that stays where it is, the first and the
            // last word of a source are enough.
            if (own.size() > 1 && sameDate(own.get(own.size() - 2).event, event) && sameDate(own.get(own.size() - 1).event, event)) {
                own.get(own.size() - 1).event = event;
                unsaved = true;
                learnt = true;
                changed();
            } else {
                note(event);
            }
            identify(subject.updatedBy(event.subject()));
        }

        /** Takes over what a source now tells about the company without counting it as news about the event. */
        void describe(String sourceName, EventSubject told) {
            Noted latest = notedBy(sourceName);
            if (latest == null) return;
            EventSubject now = latest.event.subject().updatedBy(told);
            if (now.equals(latest.event.subject())) return;
            latest.event = latest.event.withSubject(now);
            unsaved = true;
            changed();
            identify(subject.updatedBy(told));
        }

        /** The subject as it is known now; one that gained an ISIN or a ticker is found by it from here on. */
        private void identify(EventSubject known) {
            List<String> before = keys(subject);
            subject = known;
            for (String key : keys(known)) {
                if (!before.contains(key)) bySubject.computeIfAbsent(key, unused -> new ArrayList<>()).add(this);
            }
        }

        void revise(EventTiming before) {
            revision++;
            previous = before;
            entry = null;
        }

        private Noted notedBy(String sourceName) {
            for (int index = observations.size() - 1; index >= 0; index--) {
                if (observations.get(index).event.source().name().equalsIgnoreCase(sourceName)) return observations.get(index);
            }
            return null;
        }

        MarketEvent latestOf(String sourceName) {
            Noted noted = notedBy(sourceName);
            return noted == null ? null : noted.event;
        }

        /** The latest observation per source, best ranked source first; one that took the date back comes last. */
        List<MarketEvent> current() {
            if (current != null) return current;
            Map<String, MarketEvent> latest = new LinkedHashMap<>();
            for (Noted noted : observations) latest.put(noted.event.source().name().toLowerCase(Locale.ROOT), noted.event);
            List<MarketEvent> result = new ArrayList<>(latest.values());
            // Stable: sources of equal rank keep the order in which they first delivered.
            result.sort(Comparator.comparing((MarketEvent event) -> event.status() == EventStatus.WITHDRAWN)
                    .thenComparingInt(event -> rank(event.source().name())));
            current = result;
            return result;
        }

        boolean sameEvent(MarketEvent event) {
            if (kind != event.kind() || !subject.sameAs(event.subject())) return false;
            List<MarketEvent> current = current();
            // Two figures of one country share a reporting period; what the date is called decides first.
            if (kind.titled() && !sameTitle(current.get(0), event)) return false;
            boolean periods = !event.period().isEmpty() && current.stream().anyMatch(known -> !known.period().isEmpty());
            if (periods) return current.stream().anyMatch(known -> known.period().equalsIgnoreCase(event.period()));
            boolean dated = current.stream().anyMatch(known -> known.timing().dated());
            if (!event.timing().dated()) return !dated;
            if (!dated) return kind.earnings();
            if (current.stream().anyMatch(known -> event.timing().date().equals(known.timing().date()))) return true;
            if (!kind.earnings()) return false;
            MarketEvent own = latestOf(event.source().name());
            if (own != null && own.timing().dated()) {
                // The same source names another day: a postponement while the old day was still ahead, the next quarter otherwise.
                boolean pending = own.timing().window().map(window -> window.latest().isAfter(event.source().observedAt())).orElse(false);
                return pending && daysApart(own.timing(), event.timing()) <= RESCHEDULE_DAYS;
            }
            // Another source: the same report when the days lie close together; shown as a conflict.
            return current.stream().filter(known -> known.timing().dated())
                    .anyMatch(known -> daysApart(known.timing(), event.timing()) <= SAME_EVENT_DAYS);
        }

        private static boolean sameTitle(MarketEvent known, MarketEvent event) {
            String first = known.details() instanceof EventDetails.Economic economic ? economic.title() : "";
            String second = event.details() instanceof EventDetails.Economic economic ? economic.title() : "";
            return first.equalsIgnoreCase(second);
        }

        private static long daysApart(EventTiming first, EventTiming second) {
            return Math.abs(ChronoUnit.DAYS.between(first.date(), second.date()));
        }

        CalendarEntry entry() {
            if (entry == null) entry = joined();
            return entry;
        }

        private CalendarEntry joined() {
            List<MarketEvent> current = current();
            MarketEvent primary = current.stream().filter(event -> event.timing().dated()).findFirst().orElse(current.get(0));
            EventTiming timing = primary.timing();
            String phaseSource = "";
            StringBuilder conflict = new StringBuilder();
            for (MarketEvent other : current) {
                if (other == primary || !other.timing().dated() || !timing.dated() || other.status() == EventStatus.WITHDRAWN) continue;
                if (!other.timing().date().equals(timing.date())) {
                    if (conflict.length() == 0) conflict.append(said(primary.source().name(), primary.timing()));
                    conflict.append(", ").append(said(other.source().name(), other.timing()));
                    continue;
                }
                if (!timing.phase().known() && other.timing().phase().known()) {
                    if (timing.marketZone().equals(other.timing().marketZone())) {
                        timing = new EventTiming(timing.date(), other.timing().phase(), timing.marketZone(),
                                timing.exactTime() != null ? timing.exactTime() : other.timing().exactTime(), timing.rawText());
                        phaseSource = other.source().name();
                    } else if (timing.exactTime() == null && other.timing().exactTime() != null) {
                        // Another zone: only a documented time can be carried over, as the same instant. A bare
                        // phase belongs to the other market's trading day and says nothing about this one.
                        var moment = other.timing().exactIn(timing.marketZone()).orElseThrow();
                        if (moment.toLocalDate().equals(timing.date())) {
                            timing = EventTiming.at(timing.date(), moment.toLocalTime(), timing.marketZone()).withRawText(timing.rawText());
                            phaseSource = other.source().name();
                        }
                    }
                } else if (timing.phase().known() && other.timing().phase().known() && timing.phase() != other.timing().phase()) {
                    if (conflict.length() == 0) conflict.append(said(primary.source().name(), primary.timing()));
                    conflict.append(", ").append(said(other.source().name(), other.timing()));
                }
            }
            MarketEvent first = observations.get(0).event;
            EventTiming firstKnown = observations.stream().map(noted -> noted.event.timing()).filter(EventTiming::dated).findFirst().orElse(first.timing());
            EventStatus status = primary.status();
            if (postponed && (status == EventStatus.UNKNOWN || status == EventStatus.ESTIMATED)) status = EventStatus.POSTPONED;
            EventDetails details = current.stream().map(MarketEvent::details).filter(item -> !(item instanceof EventDetails.None))
                    .findFirst().orElse(EventDetails.NONE);
            String period = current.stream().map(MarketEvent::period).filter(text -> !text.isEmpty()).findFirst().orElse("");
            return new CalendarEntry(id, kind, subject, timing, status, primary.source(), phaseSource,
                    current.stream().map(MarketEvent::source).toList(), conflict.toString(), period, details, firstKnown, previous,
                    revision, first.source().observedAt());
        }

    }

    /** "Finviz 29.01.27 nach Handelsschluss": which day a source names, where another one names a different day. */
    static String said(String source, EventTiming timing) {
        return source + ' ' + BriefingText.shortDay(timing.date()) + (timing.phase().known() ? " " + timing.phase().label() : "");
    }
}
