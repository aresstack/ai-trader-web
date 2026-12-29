package com.aresstack.aitrader.application.subscriptions;

import java.util.List;

/** Keeps the subscriptions between two runs of the application. */
public interface SubscriptionStore {
    List<NewsSubscription> load();

    void save(List<NewsSubscription> subscriptions);

    static SubscriptionStore inMemory() {
        return new SubscriptionStore() {
            private List<NewsSubscription> kept = List.of();

            @Override public synchronized List<NewsSubscription> load() {
                return kept;
            }

            @Override public synchronized void save(List<NewsSubscription> subscriptions) {
                kept = List.copyOf(subscriptions);
            }
        };
    }
}
