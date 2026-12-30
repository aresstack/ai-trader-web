package com.aresstack.aitrader.application.insider;

import com.aresstack.aitrader.application.news.NewsSourceState;
import com.aresstack.aitrader.application.news.SymbolLookup;
import com.aresstack.aitrader.application.news.SymbolMatch;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.insider.InsiderTransaction;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Insider reports for the selected instrument. Purely additional information: a failing source
 * shows the last valid list with a warning and touches nothing else in the application.
 */
public final class InsiderTrades {
    private final InsiderTradesPort port;
    private final InsiderStore store;
    private final SymbolLookup symbols;
    private final Clock clock;
    private final Duration refreshAfter;
    private final Map<String, Instant> lastAttempt = new java.util.concurrent.ConcurrentHashMap<>();
    private final Map<String, String> lastFailure = new java.util.concurrent.ConcurrentHashMap<>();

    public InsiderTrades(InsiderTradesPort port, InsiderStore store, SymbolLookup symbols, Clock clock,
                         Duration refreshAfter) {
        this.port = Objects.requireNonNull(port);
        this.store = store == null ? InsiderStore.inMemory() : store;
        this.symbols = symbols == null ? SymbolLookup.none() : symbols;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.refreshAfter = refreshAfter == null ? Duration.ofMinutes(15) : refreshAfter;
    }

    /**
     * @param symbol symbol the reports were asked for; unknown when none is assigned
     * @param ledger the reports; empty without symbol or data
     * @param state  whether the list is fresh, the last valid state or missing
     * @param source name of the source the list came from
     */
    public record Result(SymbolMatch symbol, InsiderLedger ledger, NewsSourceState state, String source) {
    }

    public String sourceLabel() {
        return port.label();
    }

    public String accessNote() {
        return port.accessNote();
    }

    public SymbolMatch symbolOf(Instrument instrument) {
        if (instrument == null) return SymbolMatch.none("");
        return Objects.requireNonNullElse(symbols.symbolOf(instrument), SymbolMatch.none(""));
    }

    /** Reports of the instrument's issuer; without an assigned symbol nothing is asked and nothing guessed. */
    public Result load(Instrument instrument, boolean force) {
        SymbolMatch symbol = symbolOf(instrument);
        if (!symbol.known()) {
            return new Result(symbol, new InsiderLedger(List.of()), NewsSourceState.off(
                    symbol.note().isBlank() ? "Kein US-Symbol zugeordnet" : symbol.note()), port.label());
        }
        return load(symbol, force);
    }

    /** The reports kept from earlier, without asking the source; empty when there are none. */
    public Optional<Result> known(Instrument instrument) {
        SymbolMatch symbol = symbolOf(instrument);
        if (!symbol.known()) return Optional.empty();
        return store.read(symbol.symbol()).map(snapshot -> result(symbol, Optional.of(snapshot), lastFailure.get(symbol.symbol())));
    }

    public Result load(SymbolMatch symbol, boolean force) {
        String key = symbol.symbol();
        Instant now = clock.instant();
        Optional<InsiderStore.Snapshot> known = store.read(key);
        Instant attempted = lastAttempt.get(key);
        if (!force && attempted != null && Duration.between(attempted, now).compareTo(refreshAfter) < 0) {
            return result(symbol, known, lastFailure.get(key));
        }
        lastAttempt.put(key, now);
        String failure;
        try {
            java.util.Set<String> held = new java.util.HashSet<>();
            known.ifPresent(snapshot -> snapshot.lines().forEach(line -> held.add(line.filingId())));
            List<InsiderTransaction> fresh = port.load(key, held);
            if (fresh != null) {
                // An issuer without reports is a valid answer; earlier lines stay, a report is never withdrawn silently.
                InsiderStore.Snapshot snapshot = new InsiderStore.Snapshot(port.provider(), now,
                        merged(known.map(InsiderStore.Snapshot::lines).orElse(List.of()), fresh));
                store.write(key, snapshot);
                lastFailure.remove(key);
                return result(symbol, Optional.of(snapshot), null);
            }
            failure = "Quelle lieferte keine Antwort";
        } catch (RuntimeException problem) {
            failure = problem.getMessage() == null || problem.getMessage().isBlank()
                    ? problem.getClass().getSimpleName() : problem.getMessage();
        }
        lastFailure.put(key, failure);
        return result(symbol, known, failure);
    }

    /** Take over lines the user imported by hand, e.g. a table copied from a website. */
    public Result importLines(SymbolMatch symbol, String provider, List<InsiderTransaction> lines) {
        Instant now = clock.instant();
        Optional<InsiderStore.Snapshot> known = store.read(symbol.symbol());
        // Reports already held, e.g. read from the original source, are not replaced by a copied table.
        java.util.Set<String> held = new java.util.HashSet<>();
        known.ifPresent(snapshot -> snapshot.lines().forEach(line -> held.add(line.filingId())));
        List<InsiderTransaction> added = lines.stream().filter(line -> !held.contains(line.filingId())).toList();
        InsiderStore.Snapshot snapshot = new InsiderStore.Snapshot(provider, now,
                merged(known.map(InsiderStore.Snapshot::lines).orElse(List.of()), added));
        store.write(symbol.symbol(), snapshot);
        return result(symbol, Optional.of(snapshot), lastFailure.get(symbol.symbol()));
    }

    private Result result(SymbolMatch symbol, Optional<InsiderStore.Snapshot> snapshot, String failure) {
        if (snapshot.isEmpty()) {
            return new Result(symbol, new InsiderLedger(List.of()),
                    failure == null ? NewsSourceState.off("Noch nicht geladen") : NewsSourceState.failed(failure), port.label());
        }
        NewsSourceState state = failure == null ? NewsSourceState.ok(snapshot.get().fetchedAt())
                : NewsSourceState.stale(failure, snapshot.get().fetchedAt());
        return new Result(symbol, new InsiderLedger(snapshot.get().lines()), state, port.label());
    }

    /** Known reports stay; a report delivered again replaces its stored lines as a whole. */
    private static List<InsiderTransaction> merged(List<InsiderTransaction> known, List<InsiderTransaction> fresh) {
        java.util.Set<String> delivered = new java.util.HashSet<>();
        for (InsiderTransaction line : fresh) delivered.add(line.filingId());
        List<InsiderTransaction> result = new ArrayList<>();
        for (InsiderTransaction line : known) if (!delivered.contains(line.filingId())) result.add(line);
        result.addAll(fresh);
        return result;
    }
}
