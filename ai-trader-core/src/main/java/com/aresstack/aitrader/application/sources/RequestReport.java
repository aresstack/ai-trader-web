package com.aresstack.aitrader.application.sources;

import java.time.Duration;

/**
 * Takes in how the requests of a reader went that asks on its own schedule, with nobody waiting for the answer:
 * the exchange rates of the day, the interest curves. The reader needs not know who listens; for the program's
 * list of data sources see {@link Watched#requests}.
 */
public interface RequestReport {
    /** The provider answered; zero items mean that it had nothing to give. */
    void answered(int items, Duration took);

    /** No answer came, or none that can be used. The reason is shown to the user. */
    void failed(String reason, Duration took);

    /** Nobody listens, e.g. in a test. */
    static RequestReport none() {
        return new RequestReport() {
            @Override public void answered(int items, Duration took) {
            }

            @Override public void failed(String reason, Duration took) {
            }
        };
    }
}
