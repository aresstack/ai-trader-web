package com.aresstack.aitrader.application.trading.history;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.history.ImportPreview;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.PerformanceReport;
import com.aresstack.aitrader.domain.trading.history.PositionGroup;

import java.util.List;
import java.util.Optional;

/**
 * The user's real trades from imported export files: preview, idempotent import, FIFO lots and
 * grouping into trade ideas. Data stays on the user's machine.
 */
public interface TradeHistory {
    /** What the file would import; picks the reader that recognises it. */
    ImportPreview preview(String fileName, byte[] content);

    /** Store the previewed rows; rows of the same file content already stored are skipped. Returns the number added. */
    int commit(ImportPreview preview);

    /** Told after new rows were stored, on any thread, until closed. One import is enough for every window. */
    default Subscription onChange(Runnable listener) {
        return () -> { };
    }

    List<ImportedTrade> trades();

    /** Buys and sells grouped from first piece to flat, with FIFO matches. */
    List<PositionGroup> groups();

    Optional<PositionGroup> group(String id);

    /** Tie a group to a plan, e.g. when two strategies traded the same instrument. */
    void assign(String groupId, PlanId plan);

    /** Key figures of the real history only. */
    PerformanceReport report();

    static TradeHistory unavailable(String reason) {
        return new TradeHistory() {
            @Override public ImportPreview preview(String fileName, byte[] content) { throw new UnsupportedOperationException(reason); }
            @Override public int commit(ImportPreview preview) { throw new UnsupportedOperationException(reason); }
            @Override public List<ImportedTrade> trades() { return List.of(); }
            @Override public List<PositionGroup> groups() { return List.of(); }
            @Override public Optional<PositionGroup> group(String id) { return Optional.empty(); }
            @Override public void assign(String groupId, PlanId plan) { throw new UnsupportedOperationException(reason); }
            @Override public PerformanceReport report() { throw new UnsupportedOperationException(reason); }
        };
    }
}
