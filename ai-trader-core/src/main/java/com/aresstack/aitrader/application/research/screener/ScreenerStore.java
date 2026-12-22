package com.aresstack.aitrader.application.research.screener;

import com.aresstack.aitrader.domain.research.screener.ScreenerProfile;
import com.aresstack.aitrader.domain.research.screener.ScreenerRun;
import com.aresstack.aitrader.domain.research.screener.SymbolLink;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** Persists screener profiles, accepted runs and symbol assignments. Runs are appended, never rewritten. */
public interface ScreenerStore {
    /** Stored profiles; empty when profiles were never saved (a fresh installation). */
    Optional<List<ScreenerProfile>> profiles();

    void saveProfiles(List<ScreenerProfile> profiles);

    /** The newest accepted run of a profile. */
    Optional<ScreenerRun> latestRun(String profileId);

    void appendRun(ScreenerRun run);

    List<SymbolLink> links();

    void saveLinks(Collection<SymbolLink> links);
}
