package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.profiles.IndicatorProfileSet;

/** Persists the user's indicator profiles; an absent store yields an empty set. */
public interface IndicatorProfileStore {
    IndicatorProfileSet load();

    void save(IndicatorProfileSet profiles);
}
