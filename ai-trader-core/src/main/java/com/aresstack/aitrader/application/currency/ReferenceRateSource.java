package com.aresstack.aitrader.application.currency;

import com.aresstack.aitrader.application.port.Subscription;

/**
 * Where the daily reference rates come from. Reading the table never waits: a source keeps the last
 * rates at hand, fetches newer ones by itself in the background and says when they are there.
 */
public interface ReferenceRateSource {
    /** The rates at hand; empty until the first ones were read. */
    ReferenceRateTable table();

    /** Why there are no rates or no newer ones, for the user; empty when all is well. */
    String problem();

    /** Asks again at once if the last attempt failed. A source that asks nobody has nothing to do. */
    default void readAgain() {
    }

    /** Told after a new table, on the thread that fetched it. */
    Subscription onChange(Runnable listener);

    /** A source that never changes, e.g. in a test. */
    static ReferenceRateSource fixed(ReferenceRateTable table) {
        return new ReferenceRateSource() {
            @Override public ReferenceRateTable table() { return table; }
            @Override public String problem() { return ""; }
            @Override public Subscription onChange(Runnable listener) { return () -> { }; }
        };
    }
}
