package com.aresstack.aitrader.application.search;

import com.aresstack.aitrader.application.indexes.IndexGuide;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * A provider's instrument search with the right hits first.
 *
 * <p>Two things are added to the provider's answer. The well-known instruments of the {@link InstrumentDirectory}
 * that the text may mean are asked for directly by their ISIN, because providers often list them far back or not at
 * all. And all hits are put into order by how well they fit ({@link InstrumentRanking}); the provider sends them
 * without any statement on that.
 *
 * <p>Nothing is invented: a known instrument only appears when the provider has its details.
 */
public final class RankedInstrumentSearch implements InstrumentSearchPort {
    private static final System.Logger LOG = System.getLogger(RankedInstrumentSearch.class.getName());
    /** More than this many known instruments for one text are too vague to be asked for one by one. */
    static final int MAX_KNOWN = 8;
    /** How long the provider's own hits wait for known instruments that are still being asked for. */
    private static final Duration PATIENCE = Duration.ofSeconds(2);
    /** How long an ISIN counts as unknown to the provider; long enough for typing on, short if it was a slip. */
    private static final Duration UNKNOWN_FOR = Duration.ofMinutes(1);

    private final InstrumentSearchPort provider;
    private final CompletableFuture<InstrumentDirectory> directory;
    private final Duration patience;
    private final ConcurrentMap<String, CompletableFuture<Optional<Instrument>>> asked = new ConcurrentHashMap<>();
    private final Map<String, Long> unknown = new ConcurrentHashMap<>();

    /** @param directory read in the background right away, so that nobody waits for a long list at the start */
    public RankedInstrumentSearch(InstrumentSearchPort provider, Supplier<InstrumentDirectory> directory) {
        this(provider, CompletableFuture.supplyAsync(directory).exceptionally(failure -> {
            LOG.log(System.Logger.Level.ERROR, "Bekannte Werte nicht lesbar; die Suche zeigt nur die Treffer des Brokers", failure);
            return InstrumentDirectory.empty();
        }), PATIENCE);
    }

    RankedInstrumentSearch(InstrumentSearchPort provider, InstrumentDirectory directory, Duration patience) {
        this(provider, CompletableFuture.completedFuture(directory), patience);
    }

    private RankedInstrumentSearch(InstrumentSearchPort provider, CompletableFuture<InstrumentDirectory> directory, Duration patience) {
        this.provider = Objects.requireNonNull(provider, "provider");
        this.directory = directory;
        this.patience = Objects.requireNonNull(patience, "patience");
    }

    @Override public List<Instrument> search(String query) {
        return find(query).instruments();
    }

    @Override public InstrumentSearchResult find(String text) {
        SearchQuery query = SearchQuery.of(text);
        if (query.isEmpty()) return provider.find(text);
        return query.mayBeNumber() ? byNumber(query) : byName(query);
    }

    @Override public Optional<Instrument> resolve(String instrumentId) {
        return provider.resolve(instrumentId);
    }

    @Override public Optional<String> commonName(Instrument instrument) {
        // An index is called the same in every window as in the list of all indexes.
        IndexGuide indexes = IndexGuide.bundled();
        return indexes.about(instrument.isin()).or(() -> indexes.about(instrument.id())).map(IndexGuide.About::name)
                .or(() -> known(instrument).map(KnownInstrument::name))
                .or(() -> listed(instrument).filter(share -> !share.isIndex()).map(share -> PlainName.of(instrument.name())));
    }

    @Override public Optional<String> commonSign(Instrument instrument) {
        return known(instrument).flatMap(directory.join()::sign);
    }

    private Optional<KnownInstrument> known(Instrument instrument) {
        return listed(instrument).filter(KnownInstrument::wellNamed);
    }

    private Optional<KnownInstrument> listed(Instrument instrument) {
        InstrumentDirectory known = directory.join();
        return known.byIsin(instrument.isin()).or(() -> known.byIsin(instrument.id()));
    }

    @Override public boolean means(String text, Instrument instrument) {
        SearchQuery query = SearchQuery.of(text);
        return query.isNumberOf(instrument) || InstrumentSearchPort.super.means(text, instrument)
                || directory.join().named(query).filter(known -> is(instrument, known.isin())).isPresent();
    }

    /** The provider finds an ISIN or WKN itself; only when it does not, the number is asked for directly. */
    private InstrumentSearchResult byNumber(SearchQuery query) {
        InstrumentSearchResult found = null;
        RuntimeException failure = null;
        try {
            found = provider.find(query.text());
        } catch (RuntimeException failed) {
            failure = failed;
        }
        if (found != null && found.instruments().stream().anyMatch(query::isNumberOf)) return ordered(query, found, Map.of());
        // "EURO50" looks like a WKN as well, so the names are considered, too.
        Map<String, CompletableFuture<Optional<Instrument>>> known = askFor(candidates(query));
        if (query.isIsin()) known.putIfAbsent(query.number(), askFor(query.number()));
        return combined(query, found, failure, known);
    }

    private InstrumentSearchResult byName(SearchQuery query) {
        // Asked for at the same time as the search itself, so that they cost no extra waiting.
        Map<String, CompletableFuture<Optional<Instrument>>> known = askFor(candidates(query));
        InstrumentSearchResult found = null;
        RuntimeException failure = null;
        try {
            found = provider.find(query.text());
            // "Apple Aktie" is no name; without the second word the provider may know it.
            if (found.instruments().isEmpty() && !query.textWithoutRequestWords().isEmpty()) {
                found = provider.find(query.textWithoutRequestWords());
            }
        } catch (RuntimeException failed) {
            failure = failed;
        }
        return combined(query, found, failure, known);
    }

    private List<KnownInstrument> candidates(SearchQuery query) {
        return directory.join().candidates(query, MAX_KNOWN);
    }

    private Map<String, CompletableFuture<Optional<Instrument>>> askFor(List<KnownInstrument> candidates) {
        Map<String, CompletableFuture<Optional<Instrument>>> answers = new LinkedHashMap<>();
        for (KnownInstrument candidate : candidates) answers.put(candidate.isin(), askFor(candidate.isin()));
        return answers;
    }

    /**
     * Asks the provider for one instrument in the background. Searches that follow each other quickly share the
     * request. It is never interrupted: a late answer is still of use for the next search, and interrupting a
     * request may cost the whole connection.
     */
    private CompletableFuture<Optional<Instrument>> askFor(String isin) {
        Long until = unknown.get(isin);
        if (until != null) {
            if (System.nanoTime() - until < 0) return CompletableFuture.completedFuture(Optional.empty());
            unknown.remove(isin);
        }
        CompletableFuture<Optional<Instrument>> answer = new CompletableFuture<>();
        CompletableFuture<Optional<Instrument>> running = asked.putIfAbsent(isin, answer);
        if (running != null) return running;
        Thread.startVirtualThread(() -> {
            try {
                Optional<Instrument> instrument = details(isin);
                if (instrument.isEmpty()) unknown.put(isin, System.nanoTime() + UNKNOWN_FOR.toNanos());
                asked.remove(isin);
                answer.complete(instrument);
            } catch (Throwable failure) {
                asked.remove(isin);
                answer.completeExceptionally(failure);
            }
        });
        return answer;
    }

    private Optional<Instrument> details(String isin) {
        try {
            return provider.resolve(isin);
        } catch (RuntimeException failure) {
            // A failure says nothing about the instrument.
            return provider.resolve(isin);
        }
    }

    /** The provider's hits together with the known instruments it did not list itself, best first. */
    private InstrumentSearchResult combined(SearchQuery query, InstrumentSearchResult found, RuntimeException failure,
                                            Map<String, CompletableFuture<Optional<Instrument>>> known) {
        InstrumentSearchResult listed = found == null ? InstrumentSearchResult.of(List.of()) : found;
        Map<String, Instrument> added = new LinkedHashMap<>();
        int missing = 0;
        long deadline = System.nanoTime() + patience.toNanos();
        for (Map.Entry<String, CompletableFuture<Optional<Instrument>>> entry : known.entrySet()) {
            if (listed.instruments().stream().anyMatch(instrument -> is(instrument, entry.getKey()))) continue;
            Optional<Instrument> instrument = await(entry.getValue(), deadline);
            if (instrument.isPresent()) added.put(entry.getKey(), instrument.get());
            else missing++;
        }
        // Without any hit of its own, the provider's failure is the answer.
        if (added.isEmpty() && failure != null) throw failure;
        InstrumentSearchResult result = ordered(query, listed, added);
        if (LOG.isLoggable(System.Logger.Level.INFO)) {
            LOG.log(System.Logger.Level.INFO, "Suche \"" + query.text() + "\": " + (failure != null ? "Anfrage gescheitert ("
                    + failure.getMessage() + ")" : listed.totalHits() + " Treffer, davon " + listed.unresolvedIds().size() + " ohne Details")
                    + "; bekannte Werte: " + (known.size() - added.size() - missing) + " schon dabei, " + added.size()
                    + " ergänzt, " + missing + " nicht zu bekommen"
                    + (result.instruments().isEmpty() ? "" : "; zuerst " + result.instruments().getFirst().name()));
        }
        return result;
    }

    private InstrumentSearchResult ordered(SearchQuery query, InstrumentSearchResult listed, Map<String, Instrument> added) {
        List<Instrument> instruments = new ArrayList<>(listed.instruments());
        instruments.addAll(added.values());
        // What the provider listed without details may be among the instruments asked for directly.
        List<String> unresolved = listed.unresolvedIds().stream().filter(id -> !added.containsKey(id)).toList();
        int alreadyCounted = listed.unresolvedIds().size() - unresolved.size();
        return new InstrumentSearchResult(InstrumentRanking.order(query, instruments, directory.join()),
                listed.totalHits() + added.size() - alreadyCounted, unresolved, listed.omittedHits());
    }

    private static boolean is(Instrument instrument, String isin) {
        return isin.equalsIgnoreCase(instrument.id()) || isin.equalsIgnoreCase(instrument.isin());
    }

    private static Optional<Instrument> await(CompletableFuture<Optional<Instrument>> answer, long deadline) {
        try {
            return answer.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException | ExecutionException unavailable) {
            // Known instruments are an addition; the search goes on without the ones that cannot be had.
            return Optional.empty();
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Suche abgebrochen.", interrupted);
        }
    }
}
