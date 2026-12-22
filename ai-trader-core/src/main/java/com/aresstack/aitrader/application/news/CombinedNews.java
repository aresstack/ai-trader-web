package com.aresstack.aitrader.application.news;

import com.aresstack.aitrader.application.LiveNews;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The broker's headlines together with one additional source. The broker feed stays the base: when
 * the additional source fails, its last valid list is shown with a warning, or nothing of it, and
 * the broker headlines are delivered unchanged.
 */
public final class CombinedNews {
    private final ExternalNewsPort external;
    private final ExternalNewsStore store;
    private final SymbolLookup symbols;
    private final Clock clock;
    private final Duration refreshAfter;
    private final NewsMerger merger = new NewsMerger();
    private final Map<String, Instant> lastAttempt = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> lastFailure = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * @param refreshAfter a listing is read from the source again at the earliest after this time, so
     *                     switching instruments or windows does not hammer the source
     */
    public CombinedNews(ExternalNewsPort external, ExternalNewsStore store, SymbolLookup symbols, Clock clock,
                        Duration refreshAfter) {
        this.external = Objects.requireNonNull(external);
        this.store = store == null ? ExternalNewsStore.inMemory() : store;
        this.symbols = symbols == null ? SymbolLookup.none() : symbols;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.refreshAfter = refreshAfter == null ? Duration.ofMinutes(5) : refreshAfter;
    }

    public String externalProvider() {
        return external.provider();
    }

    public String externalLabel() {
        return external.label();
    }

    public String accessNote() {
        return external.accessNote();
    }

    /**
     * Combined list plus what was compared.
     *
     * @param symbol        symbol the company news were asked for; unknown when no instrument was given
     *                      or none is assigned
     * @param externalState state of the additional source
     */
    public record Result(List<NewsEntry> entries, NewsComparison comparison, SymbolMatch symbol,
                         NewsSourceState externalState) {
        public Result {
            entries = List.copyOf(entries);
        }

        public Optional<NewsEntry> entry(String id) {
            for (NewsEntry entry : entries) {
                if (entry.id().equals(id)) return Optional.of(entry);
                for (NewsEntry similar : entry.similar()) if (similar.id().equals(id)) return Optional.of(similar);
            }
            return Optional.empty();
        }

        /** Rows for the news table. */
        public List<NewsHeadline> headlines() {
            return entries.stream().map(NewsEntry::headline).toList();
        }
    }

    /**
     * Merge broker headlines that were already loaded with the additional source.
     *
     * @param comdirect      headlines of the broker feed; empty when the load failed
     * @param comdirectState outcome of the broker load
     * @param instrument     selected instrument whose company news are added; null for market news only
     */
    public Result combine(List<NewsHeadline> comdirect, NewsSourceState comdirectState, Instrument instrument) {
        Instant now = clock.instant();
        SymbolMatch symbol = instrument == null ? SymbolMatch.none("") : Objects.requireNonNullElse(
                symbols.symbolOf(instrument), SymbolMatch.none(""));
        Listing market = listing(external.provider() + "/market", () -> external.marketNews(now), now);
        List<ExternalNewsItem> items = new ArrayList<>(market.items());
        NewsSourceState state = market.state();
        if (symbol.known()) {
            Listing company = listing(external.provider() + "/company/" + symbol.symbol(),
                    () -> external.companyNews(symbol.symbol(), now), now);
            for (ExternalNewsItem item : company.items()) items.add(item.withLinks(companyLinks(item, symbol)));
            state = worse(state, company.state());
        }
        NewsMerger.Result merged = merger.merge(comdirect, comdirectState,
                new NewsMerger.External(external.provider(), external.label(), items, state));
        List<NewsEntry> entries = instrument == null || !symbol.known() ? merged.entries()
                : merged.entries().stream().map(entry -> tagged(entry, symbol.symbol(), instrument.id())).toList();
        return new Result(entries, merged.comparison(), symbol, state);
    }

    /** Load the broker headlines through the given feed and combine them. A failing feed is reported, not thrown. */
    public Result load(LiveNews feed, Instant since, Instrument instrument) {
        List<NewsHeadline> headlines = List.of();
        NewsSourceState state;
        try {
            headlines = feed.load(since);
            state = NewsSourceState.ok(clock.instant());
        } catch (RuntimeException failure) {
            state = NewsSourceState.failed(message(failure));
        }
        return combine(headlines, state, instrument);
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
                : "/company/" + symbol.strip().toUpperCase(java.util.Locale.ROOT));
        List<ExternalNewsItem> known = store.read(key).map(ExternalNewsStore.Listing::items).orElse(List.of());
        store.write(key, new ExternalNewsStore.Listing(now, remember(items, known)));
        lastAttempt.put(key, now);
        lastFailure.remove(key);
    }

    private static List<NewsLink> companyLinks(ExternalNewsItem item, SymbolMatch symbol) {
        List<NewsLink> links = new ArrayList<>(item.links());
        links.removeIf(link -> link.scope() == NewsScope.COMPANY && link.key().equalsIgnoreCase(symbol.symbol()));
        links.add(NewsLink.company(symbol.symbol(), symbol.certain()));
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

    private record Listing(List<ExternalNewsItem> items, NewsSourceState state) {
    }

    private interface Source {
        List<ExternalNewsItem> read();
    }

    /**
     * Read one listing, at most once per refresh interval. An empty or failed read keeps the last
     * valid list and reports it as stale; first observations survive every refresh.
     */
    private Listing listing(String key, Source source, Instant now) {
        Optional<ExternalNewsStore.Listing> known = store.read(key);
        Instant attempted = lastAttempt.get(key);
        if (attempted != null && Duration.between(attempted, now).compareTo(refreshAfter) < 0) {
            String failure = lastFailure.get(key);
            if (known.isEmpty()) return new Listing(List.of(), NewsSourceState.failed(failure == null ? "" : failure));
            return new Listing(known.get().items(), failure == null ? NewsSourceState.ok(known.get().fetchedAt())
                    : NewsSourceState.stale(failure, known.get().fetchedAt()));
        }
        lastAttempt.put(key, now);
        String failure;
        try {
            List<ExternalNewsItem> fresh = source.read();
            if (fresh != null && !fresh.isEmpty()) {
                List<ExternalNewsItem> remembered = remember(fresh, known.map(ExternalNewsStore.Listing::items).orElse(List.of()));
                store.write(key, new ExternalNewsStore.Listing(now, remembered));
                lastFailure.remove(key);
                return new Listing(remembered, NewsSourceState.ok(now));
            }
            failure = "Quelle lieferte eine leere Liste";
        } catch (RuntimeException problem) {
            failure = message(problem);
        }
        lastFailure.put(key, failure);
        if (known.isEmpty()) return new Listing(List.of(), NewsSourceState.failed(failure));
        return new Listing(known.get().items(), NewsSourceState.stale(failure, known.get().fetchedAt()));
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

    private static NewsSourceState worse(NewsSourceState left, NewsSourceState right) {
        return right.status().ordinal() > left.status().ordinal() ? right : left;
    }

    private static String message(RuntimeException failure) {
        String text = failure.getMessage();
        return text == null || text.isBlank() ? failure.getClass().getSimpleName() : text;
    }
}
