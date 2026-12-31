package com.aresstack.aitrader.application.evidence;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/** Keeps the measurement for as long as the application runs; for tests and where no database can be opened. */
public final class InMemoryEvidenceStore implements EvidenceStore {
    private record Entry(String rules, ShareSignals share) {
    }

    private final Map<String, Entry> shares = new LinkedHashMap<>();
    private EvidenceResults results;

    @Override public synchronized Map<String, Long> stamps(String rules) {
        Map<String, Long> stamps = new LinkedHashMap<>();
        shares.forEach((key, entry) -> {
            if (entry.rules().equals(rules)) stamps.put(key, entry.share().stamp());
        });
        return stamps;
    }

    @Override public synchronized void save(String rules, ShareSignals share) {
        shares.put(share.key(), new Entry(rules, share));
    }

    @Override public void read(String rules, Consumer<ShareSignals> reader) {
        List<Entry> all;
        synchronized (this) {
            all = List.copyOf(shares.values());
        }
        for (Entry entry : all) if (entry.rules().equals(rules)) reader.accept(entry.share());
    }

    @Override public synchronized Optional<ShareSignals> share(String rules, String key) {
        return Optional.ofNullable(shares.get(key)).filter(entry -> entry.rules().equals(rules)).map(Entry::share);
    }

    @Override public synchronized void forget(String rules, Set<String> keys) {
        shares.entrySet().removeIf(entry -> !entry.getValue().rules().equals(rules) || keys.contains(entry.getKey()));
    }

    @Override public synchronized void publish(EvidenceResults results) {
        this.results = results;
    }

    @Override public synchronized Optional<EvidenceResults> results() {
        return Optional.ofNullable(results);
    }

    @Override public void close() {
    }
}
