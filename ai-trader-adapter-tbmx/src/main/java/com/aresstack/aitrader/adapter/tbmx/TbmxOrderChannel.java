package com.aresstack.aitrader.adapter.tbmx;

import java.util.function.Consumer;

/**
 * The two ways the order services talk to the provider: one answer, or a row of answers until closed.
 * The connection behind {@link #of} runs every request through {@link TbmxReadOnlyGuard}, so a
 * locked service is refused there before anything leaves the application.
 */
interface TbmxOrderChannel {
    String snapshot(String topic);

    AutoCloseable open(String topic, Consumer<String> onValue, Consumer<Throwable> onError);

    static TbmxOrderChannel of(TbmxSnapshotClient client) {
        return new TbmxOrderChannel() {
            @Override public String snapshot(String topic) {
                return client.snapshot(topic);
            }

            @Override public AutoCloseable open(String topic, Consumer<String> onValue, Consumer<Throwable> onError) {
                return client.subscribe(topic, onValue, onError);
            }
        };
    }
}
