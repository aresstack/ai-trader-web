package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.application.sources.SourceTrouble;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.news.ExternalNewsItem;
import com.aresstack.aitrader.domain.news.NewsComparison;
import com.aresstack.aitrader.domain.news.NewsEntry;
import com.aresstack.aitrader.domain.news.NewsLink;
import com.aresstack.aitrader.domain.news.NewsScope;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;

/**
 * The broker's headlines together with the additional sources. The broker feed stays the base: when
 * an additional source fails, its last valid list is shown with a warning, or nothing of it, and
 * the broker headlines and the other sources are delivered unchanged.
 *
 * <p>Every list of a source is read here for everybody: whoever wants one that is being read waits for that
 * answer instead of asking the source as well, see {@link #shared} for those who read a source on their own.
 */
public final class CombinedNews {
    /** Provider id and label under which several additional sources appear as one side of the comparison. */
    public static final String ADDITIONAL = "zusatz";
    public static final String ADDITIONAL_LABEL = "Zusatzquellen";
    private static final String EMPTY = "Quelle lieferte eine leere Liste";

    private final ExternalNewsPort external;
    private final List<ExternalNewsPort> sources;
    private final ExternalNewsStore store;
    private final SymbolLookup symbols;
    private final Clock clock;
    private final Duration refreshAfter;
    private final NewsMerger merger = new NewsMerger();
    /** When a list was last asked for, successful or not; there once the answer is. */
    private final Map<String, Instant> lastAttempt = new ConcurrentHashMap<>();
    /** Why the last attempt gave nothing; absent when it did. */
    private final Map<String, NewsSourceState> lastFailure = new ConcurrentHashMap<>();
    private final Map<String, ReentrantLock> reading = new ConcurrentHashMap<>();
    /** Counts the wishes to read again: an answer that was on its way by then does not fulfil one. */
    private final AtomicLong again = new AtomicLong();

    /**
     * @param refreshAfter a listing is read from the source again at the earliest after this time, so
     *                     switching instruments or windows does not hammer the source
     */
    public CombinedNews(ExternalNewsPort external, ExternalNewsStore store, SymbolLookup symbols, Clock clock,
                        Duration refreshAfter) {
        this(external, List.of(), store, symbols, clock, refreshAfter);
    }

    /**
     * @param external the source hand-copied lists are imported for
     * @param more     further sources read on their own; each keeps its own state, so one failing
     *                 source neither hides the others nor makes the comparison incomplete
     */
    public CombinedNews(ExternalNewsPort external, List<ExternalNewsPort> more, ExternalNewsStore store,
                        SymbolLookup symbols, Clock clock, Duration refreshAfter) {
        this.external = Objects.requireNonNull(external);
        List<ExternalNewsPort> all = new ArrayList<>();
        all.add(external);
        if (more != null) all.addAll(more);
        this.sources = List.copyOf(all);
        this.store = store == null ? ExternalNewsStore.inMemory() : store;
        this.symbols = symbols == null ? SymbolLookup.none() : symbols;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.refreshAfter = refreshAfter == null ? Duration.ofMinutes(5) : refreshAfter;
    }

    public String externalProvider() {
        return sources.size() == 1 ? external.provider() : ADDITIONAL;
    }

    public String externalLabel() {
        return sources.size() == 1 ? external.label() : ADDITIONAL_LABEL;
    }

    /** Read every source again with the next load, e.g. after the user changed the sources or an access. */
    public void readAgain() {
        again.incrementAndGet();
        lastAttempt.clear();
    }

    /** Read this one source again with the next load, because it holds something new. */
    public void readAgain(String provider) {
        again.incrementAndGet();
        lastAttempt.keySet().removeIf(key -> key.startsWith(provider + "/"));
    }

    /** Label of the source hand-copied lists belong to. */
    public String importLabel() {
        return external.label();
    }

    public String accessNote() {
        if (sources.size() == 1) return external.accessNote();
        StringBuilder text = new StringBuilder();
        for (ExternalNewsPort source : sources) {
            if (source.accessNote().isBlank()) continue;
            if (text.length() > 0) text.append("\n");
            text.append(source.label()).append(": ").append(source.accessNote());
        }
        return text.toString();
    }

    /** Name of an additional source for its provider id, also for a part of it, e.g. one subscription; the id itself when unknown. */
    public String labelOf(String provider) {
        for (ExternalNewsPort source : sources) {
            if (source.provider().equals(provider) || provider.startsWith(source.provider() + "/")) return source.label();
        }
        return provider;
    }

    /**
     * What one additional source delivered.
     *
     * @param items number of items in the list shown, fresh or last valid
     */
    public record SourceResult(String provider, String label, int items, NewsSourceState state) {
        public String describe() {
            String text = label + ": " + items + " Meldungen";
            return switch (state.status()) {
                case OK -> text;
                case STALE -> text + ", letzter gültiger Stand" + (state.message().isBlank() ? "" : " (" + state.message() + ")");
                case FAILED, OFF -> label + ": " + (state.message().isBlank() ? "nicht geladen" : state.message());
            };
        }
    }

    /**
     * Combined list plus what was compared.
     *
     * @param symbol        symbol the company news were asked for; unknown when no instrument was given
     *                      or none is assigned
     * @param externalState state of the additional sources taken together: fresh as soon as one of them is
     * @param sources       every additional source on its own
     * @param silent        why sources that were asked about one company had nothing new, each with its name
     */
    public record Result(List<NewsEntry> entries, NewsComparison comparison, SymbolMatch symbol,
                         NewsSourceState externalState, List<SourceResult> sources, List<String> silent) {
        public Result {
            entries = List.copyOf(entries);
            sources = sources == null ? List.of() : List.copyOf(sources);
            silent = silent == null ? List.of() : List.copyOf(silent);
        }
    }

    /**
     * Everything the additional sources list in general, merged with broker headlines that were already loaded.
     *
     * @param comdirect      headlines of the broker feed; empty when the load failed
     * @param comdirectState outcome of the broker load
     */
    public Result combine(List<NewsHeadline> comdirect, NewsSourceState comdirectState) {
        return combine(comdirect, comdirectState, null, source -> true, source -> false);
    }

    /**
     * What the additional sources have on one security alone, merged with the broker headlines it stands in: their lists on
     * its company, and for an index, which has none, the general news of its country's market as they were read last.
     *
     * @param asked the sources whose list on the company may be read when it is due; those of the others, like every
     *              general list, stand as they were read last
     */
    public Result about(List<NewsHeadline> comdirect, NewsSourceState comdirectState, Instrument instrument, Predicate<ExternalNewsPort> asked) {
        return combine(comdirect, comdirectState, Objects.requireNonNull(instrument), source -> false, asked);
    }

    /**
     * The list put together with what this one source holds right now, while every other source stands as it was read
     * last. For a source that says by itself when it has something new, e.g. the user's subscriptions: whoever wants to
     * see that does not wait for the others.
     */
    public Result combineAgain(String provider, List<NewsHeadline> comdirect, NewsSourceState comdirectState) {
        readAgain(provider);
        return combine(comdirect, comdirectState, null, source -> source.provider().equals(provider), source -> false);
    }

    /**
     * @param instrument null for everything
     * @param general    whether the general list of a source may be read when it is due; those of the others stand as they were read last
     * @param single     the same for its list on the company
     */
    private Result combine(List<NewsHeadline> comdirect, NewsSourceState comdirectState, Instrument instrument,
                           Predicate<ExternalNewsPort> general, Predicate<ExternalNewsPort> single) {
        Instant now = clock.instant();
        SymbolMatch symbol = instrument == null ? SymbolMatch.none("") : Objects.requireNonNullElse(
                symbols.symbolOf(instrument), SymbolMatch.none(""));
        // An index has no company news; what belongs to it is the general news of its country's market.
        String country = instrument != null && !symbol.known() && instrument.isIndex() && instrument.isin().length() >= 2
                ? instrument.isin().substring(0, 2).toUpperCase(Locale.ROOT) : "";
        List<ExternalNewsItem> items = new ArrayList<>();
        List<SourceResult> results = new ArrayList<>();
        List<String> silent = new ArrayList<>();
        NewsSourceState state = null;
        for (ExternalNewsPort source : sources) {
            Listing market = market(source, now, general.test(source));
            int count = market.items().size();
            if (instrument == null || !country.isEmpty()) items.addAll(market.items());
            NewsSourceState own = market.state();
            Listing company = symbol.known() ? company(source, symbol.symbol(), now, single.test(source)) : UNREAD;
            // A list nobody asked for yet says nothing about its source.
            if (company != UNREAD) {
                for (ExternalNewsItem item : company.items()) items.add(item.withLinks(companyLinks(item, symbol)));
                count += company.items().size();
                if (single.test(source) && silent(company.state())) silent.add(source.label() + ": " + company.state().message());
                // One source alone counts as it always did: a failing part makes it stale or failed.
                // Next to others, a source that delivers one of its two lists is still a working source.
                own = sources.size() == 1 ? worse(own, company.state()) : better(own, company.state());
            }
            results.add(new SourceResult(source.provider(), source.label(), count, own));
            state = state == null ? own : better(state, own);
        }
        NewsMerger.Result merged = merger.merge(instrument == null ? comdirect : concerning(comdirect, items, instrument), comdirectState,
                new NewsMerger.External(externalProvider(), externalLabel(), items, state));
        List<NewsEntry> entries = merged.entries();
        if (symbol.known()) entries = entries.stream().map(entry -> tagged(entry, symbol.symbol(), instrument.id())).toList();
        else if (!country.isEmpty()) entries = entries.stream().map(entry -> marketTagged(entry, country, instrument.id())).toList();
        if (instrument != null) entries = entries.stream().filter(entry -> concerns(entry, instrument.id())).toList();
        return new Result(entries, merged.comparison(), symbol, state, results, silent);
    }

    /** The broker headlines that are about the security, and those a source has as well: the same report has to become one. */
    private static List<NewsHeadline> concerning(List<NewsHeadline> comdirect, List<ExternalNewsItem> items, Instrument instrument) {
        Set<String> titles = new HashSet<>();
        for (ExternalNewsItem item : items) titles.add(NewsMerger.normalized(item.title()));
        return comdirect.stream().filter(headline -> headline.mentions(instrument.id()) || titles.contains(NewsMerger.normalized(headline.headline()))).toList();
    }

    private static boolean concerns(NewsEntry entry, String instrumentId) {
        return entry.headline().mentions(instrumentId) || entry.similar().stream().anyMatch(other -> concerns(other, instrumentId));
    }

    /** Whether a source could not answer. That it has nothing on a company, or that the user switched it off, is an answer. */
    private static boolean silent(NewsSourceState state) {
        return !state.ok() && state.status() != NewsSourceState.Status.OFF && !state.message().equals(EMPTY) && !state.message().isBlank();
    }

    /**
     * Take over a list the user copied by hand as the current state of a listing.
     *
     * @param symbol symbol of the company list; null or empty for the general market list
     */
    public void importListing(String symbol, List<ExternalNewsItem> items) {
        if (items == null || items.isEmpty()) throw new IllegalArgumentException("Die Liste enthält keine Meldungen.");
        Instant now = clock.instant();
        String key = external.provider() + (symbol == null || symbol.isBlank() ? "/market"
                : "/company/" + symbol.strip().toUpperCase(Locale.ROOT));
        List<ExternalNewsItem> known = store.read(key).map(ExternalNewsStore.Listing::items).orElse(List.of());
        store.write(key, new ExternalNewsStore.Listing(now, remember(items, known)));
        lastAttempt.put(key, now);
        lastFailure.remove(key);
    }

    /** It belongs to the symbol it was asked for: for certain only when that is the security's own and the source did not look for the company by its name. */
    private static List<NewsLink> companyLinks(ExternalNewsItem item, SymbolMatch symbol) {
        Predicate<NewsLink> asked = link -> link.scope() == NewsScope.COMPANY && link.key().equalsIgnoreCase(symbol.symbol());
        List<NewsLink> links = new ArrayList<>(item.links());
        boolean guessed = links.stream().anyMatch(link -> asked.test(link) && !link.certain());
        links.removeIf(asked);
        links.add(NewsLink.company(symbol.symbol(), symbol.certain() && !guessed));
        return links;
    }

    /** Company articles of the selected symbol carry the instrument id, so the instrument filter finds them. */
    private static NewsEntry tagged(NewsEntry entry, String symbol, String instrumentId) {
        boolean company = entry.links().stream()
                .anyMatch(link -> link.scope() == NewsScope.COMPANY && link.key().equalsIgnoreCase(symbol));
        List<NewsEntry> similar = entry.similar().stream().map(other -> tagged(other, symbol, instrumentId)).toList();
        NewsHeadline row = entry.headline();
        if (company && !row.mentions(instrumentId)) {
            List<String> ids = new ArrayList<>(row.instrumentIds());
            ids.add(instrumentId);
            row = new NewsHeadline(row.id(), row.time(), row.headline(), row.source(), ids, row.countryIds());
        }
        return new NewsEntry(row, entry.evidence(), similar, entry.kind(), entry.exclusivity(), entry.links(),
                entry.language(), entry.firstSeen(), entry.precision());
    }

    /** General news of a country's market carry the id of that country's selected index, so the instrument filter finds them. */
    private static NewsEntry marketTagged(NewsEntry entry, String country, String instrumentId) {
        boolean market = entry.links().stream()
                .anyMatch(link -> link.scope() == NewsScope.MARKET && link.key().equalsIgnoreCase(country));
        List<NewsEntry> similar = entry.similar().stream().map(other -> marketTagged(other, country, instrumentId)).toList();
        NewsHeadline row = entry.headline();
        if (market && !row.mentions(instrumentId)) {
            List<String> ids = new ArrayList<>(row.instrumentIds());
            ids.add(instrumentId);
            row = new NewsHeadline(row.id(), row.time(), row.headline(), row.source(), ids, row.countryIds());
        }
        return new NewsEntry(row, entry.evidence(), similar, entry.kind(), entry.exclusivity(), entry.links(),
                entry.language(), entry.firstSeen(), entry.precision());
    }

    /**
     * One of the sources for somebody who reads it on their own, e.g. whoever looks for the reason a share fell. What it
     * answers comes from the lists read here, so a source with a small allowance is asked once for all of them.
     */
    public ExternalNewsPort shared(ExternalNewsPort source) {
        return new ExternalNewsPort() {
            @Override public String provider() { return source.provider(); }
            @Override public String label() { return source.label(); }
            @Override public String accessNote() { return source.accessNote(); }
            @Override public boolean scarce() { return source.scarce(); }
            @Override public List<ExternalNewsItem> marketNews(Instant now) { return delivered(market(source, now, true)); }
            @Override public List<ExternalNewsItem> companyNews(String symbol, Instant now) { return delivered(company(source, symbol, now, true)); }
        };
    }

    /** What a source of its own would have answered: its list, or the reason there is no new one. */
    private static List<ExternalNewsItem> delivered(Listing listing) {
        String reason = listing.state().message();
        return switch (listing.state().status()) {
            case OK -> listing.items();
            case OFF -> throw new ExternalNewsPort.SwitchedOff(reason);
            case STALE, FAILED -> {
                if (reason.equals(EMPTY)) yield List.of();
                throw new IllegalStateException(reason);
            }
        };
    }

    private record Listing(List<ExternalNewsItem> items, NewsSourceState state) {
    }

    /** What is known of a list nobody has read yet. */
    private static final Listing UNREAD = new Listing(List.of(), NewsSourceState.failed(""));

    private interface Source {
        List<ExternalNewsItem> read();
    }

    private Listing market(ExternalNewsPort source, Instant now, boolean asked) {
        return listing(source.provider() + "/market", () -> source.marketNews(now), now, asked);
    }

    private Listing company(ExternalNewsPort source, String symbol, Instant now, boolean asked) {
        return listing(source.provider() + "/company/" + symbol, () -> source.companyNews(symbol, now), now, asked);
    }

    /**
     * Read one listing, at most once per refresh interval and once at a time.
     *
     * @param asked false to take what was read last, however old it is
     */
    private Listing listing(String key, Source source, Instant now, boolean asked) {
        if (!asked || readLately(key, now)) return standing(key);
        ReentrantLock one = reading.computeIfAbsent(key, any -> new ReentrantLock());
        one.lock();
        try {
            // Whoever had to wait here gets what the one before has just read.
            return readLately(key, now) ? standing(key) : read(key, source, now);
        } finally {
            one.unlock();
        }
    }

    private boolean readLately(String key, Instant now) {
        Instant attempted = lastAttempt.get(key);
        return attempted != null && Duration.between(attempted, now).compareTo(refreshAfter) < 0;
    }

    /** What was read last. */
    private Listing standing(String key) {
        Optional<ExternalNewsStore.Listing> known = store.read(key);
        NewsSourceState failure = lastFailure.get(key);
        if (failure != null) return withKept(known, failure);
        return known.isEmpty() || known.get().items().isEmpty() ? UNREAD
                : new Listing(known.get().items(), NewsSourceState.ok(known.get().fetchedAt()));
    }

    private Listing read(String key, Source source, Instant now) {
        long wish = again.get();
        try {
            return ask(key, source, now);
        } finally {
            lastAttempt.put(key, now);
            if (again.get() != wish) lastAttempt.remove(key, now);
        }
    }

    /**
     * An empty or failed read keeps the last valid list and reports it as stale; first observations survive every
     * refresh.
     */
    private Listing ask(String key, Source source, Instant now) {
        Optional<ExternalNewsStore.Listing> known = store.read(key);
        NewsSourceState failure;
        try {
            List<ExternalNewsItem> fresh = source.read();
            if (fresh != null && !fresh.isEmpty()) {
                List<ExternalNewsItem> remembered = remember(fresh, known.map(ExternalNewsStore.Listing::items).orElse(List.of()));
                store.write(key, new ExternalNewsStore.Listing(now, remembered));
                lastFailure.remove(key);
                return new Listing(remembered, NewsSourceState.ok(now));
            }
            failure = NewsSourceState.failed(EMPTY);
        } catch (ExternalNewsPort.SwitchedOff off) {
            // The user's choice, not an outage: the last list of a source that was switched off is not shown again.
            store.write(key, new ExternalNewsStore.Listing(now, List.of()));
            known = Optional.empty();
            failure = NewsSourceState.off(message(off));
        } catch (NotCovered elsewhere) {
            // It works, but keeps nothing of this kind, e.g. the SEC's filings, which always belong to a company.
            failure = NewsSourceState.off(message(elsewhere));
        } catch (SourceTrouble trouble) {
            // Not asked, e.g. because KeePass is not open yet: no outage either, and the last list stays.
            failure = trouble.asked() ? NewsSourceState.failed(message(trouble)) : NewsSourceState.off(message(trouble));
        } catch (RuntimeException problem) {
            failure = NewsSourceState.failed(message(problem));
        }
        lastFailure.put(key, failure);
        return withKept(known, failure);
    }

    /** The last valid list with the reason why there is no newer one, or the reason alone. */
    private static Listing withKept(Optional<ExternalNewsStore.Listing> known, NewsSourceState failure) {
        if (known.isEmpty() || known.get().items().isEmpty()) return new Listing(List.of(), failure);
        return new Listing(known.get().items(), NewsSourceState.stale(failure.message(), known.get().fetchedAt()));
    }

    /** Fresh items keep the first observation stored for the same article. */
    private static List<ExternalNewsItem> remember(List<ExternalNewsItem> fresh, List<ExternalNewsItem> known) {
        Map<String, Instant> firstSeen = new LinkedHashMap<>();
        for (ExternalNewsItem item : known) firstSeen.merge(item.canonicalUrl(), item.firstSeen(), (a, b) -> a.isBefore(b) ? a : b);
        List<ExternalNewsItem> result = new ArrayList<>();
        for (ExternalNewsItem item : fresh) {
            Instant earlier = firstSeen.get(item.canonicalUrl());
            result.add(earlier != null && earlier.isBefore(item.firstSeen()) ? item.withFirstSeen(earlier) : item);
        }
        return result;
    }

    private static NewsSourceState better(NewsSourceState left, NewsSourceState right) {
        return right.status().ordinal() < left.status().ordinal() ? right : left;
    }

    private static NewsSourceState worse(NewsSourceState left, NewsSourceState right) {
        return right.status().ordinal() > left.status().ordinal() ? right : left;
    }

    private static String message(RuntimeException failure) {
        String text = failure.getMessage();
        return text == null || text.isBlank() ? failure.getClass().getSimpleName() : text;
    }
}
