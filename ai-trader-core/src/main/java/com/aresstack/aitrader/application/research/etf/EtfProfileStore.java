package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfProfile;

import java.util.List;

/** Where the screener's profiles are kept; an empty store means the defaults apply. */
public interface EtfProfileStore {
    List<EtfProfile> load();

    void save(List<EtfProfile> profiles);

    /** Keeps profiles for the running session only. */
    static EtfProfileStore inMemory() {
        return new EtfProfileStore() {
            private volatile List<EtfProfile> values = List.of();

            @Override public List<EtfProfile> load() { return values; }

            @Override public void save(List<EtfProfile> profiles) { values = List.copyOf(profiles); }
        };
    }
}
