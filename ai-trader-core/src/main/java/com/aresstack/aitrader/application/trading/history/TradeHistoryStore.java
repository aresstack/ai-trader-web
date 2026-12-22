package com.aresstack.aitrader.application.trading.history;

import com.aresstack.aitrader.domain.trading.history.ImportedTrade;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Keeps imported trades and their plan assignments on the user's machine. Owned by the history
 * package, which may extend it; not part of the frozen contract.
 */
public interface TradeHistoryStore {
    List<ImportedTrade> trades();

    /** Add trades; a trade whose id is already stored is skipped. Returns the number added. */
    int append(List<ImportedTrade> trades);

    /** Plan id by position group id. */
    Map<String, String> assignments();

    void assign(String groupId, String planId);

    static TradeHistoryStore inMemory() {
        Map<String, ImportedTrade> trades = new LinkedHashMap<>();
        Map<String, String> assignments = new LinkedHashMap<>();
        return new TradeHistoryStore() {
            @Override public synchronized List<ImportedTrade> trades() { return new ArrayList<>(trades.values()); }
            @Override public synchronized int append(List<ImportedTrade> added) {
                int count = 0;
                for (ImportedTrade trade : added) {
                    if (trades.putIfAbsent(trade.id(), trade) == null) count++;
                }
                return count;
            }
            @Override public synchronized Map<String, String> assignments() { return new LinkedHashMap<>(assignments); }
            @Override public synchronized void assign(String groupId, String planId) { assignments.put(groupId, planId); }
        };
    }
}
