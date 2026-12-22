package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps plans with all their versions on the user's machine. Implementations migrate older
 * files, keep a backup before they rewrite one and survive a crash between two writes.
 */
public interface TradePlanStore {
    List<TradePlan> load();

    /** Store a plan with all its versions; an existing plan of the same id is replaced as a whole. */
    void save(TradePlan plan);

    /** Plans kept for the lifetime of the process only. */
    static TradePlanStore inMemory() {
        Map<String, TradePlan> plans = new LinkedHashMap<>();
        return new TradePlanStore() {
            @Override public synchronized List<TradePlan> load() { return new ArrayList<>(plans.values()); }
            @Override public synchronized void save(TradePlan plan) { plans.put(plan.id().value(), plan); }
        };
    }
}
