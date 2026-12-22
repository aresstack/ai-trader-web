package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.application.research.screener.ScreenerStore;
import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Keeps screener data for the lifetime of the process, e.g. in tests or when no data directory is available. */
public final class InMemoryScreenerStore implements ScreenerStore {
    private List<ScreenerProfile> profiles;
    private final List<ScreenerRun> runs = new ArrayList<>();
    private List<SymbolLink> links = List.of();

    @Override public synchronized Optional<List<ScreenerProfile>> profiles() {
        return Optional.ofNullable(profiles);
    }

    @Override public synchronized void saveProfiles(List<ScreenerProfile> values) {
        profiles = List.copyOf(values);
    }

    @Override public synchronized Optional<ScreenerRun> latestRun(String profileId) {
        for (int i = runs.size() - 1; i >= 0; i--) if (runs.get(i).profileId().equals(profileId)) return Optional.of(runs.get(i));
        return Optional.empty();
    }

    @Override public synchronized void appendRun(ScreenerRun run) {
        runs.add(run);
    }

    /** Every accepted run in the order it was taken over. */
    public synchronized List<ScreenerRun> runs() {
        return List.copyOf(runs);
    }

    @Override public synchronized List<SymbolLink> links() {
        return links;
    }

    @Override public synchronized void saveLinks(Collection<SymbolLink> values) {
        links = List.copyOf(values);
    }
}
