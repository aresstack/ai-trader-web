package com.aresstack.aitrader.application.today;

import com.aresstack.aitrader.application.port.Subscription;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The cards of the page "Heute". Every feature that has something to say there registers its card when it is
 * installed, before or after the page exists; the page shows whatever is registered.
 */
public final class TodayCards {
    private final Map<String, TodayCard> cards = new LinkedHashMap<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();

    /** Adds a card; one with the same key takes the place of the earlier one. */
    public TodayCards register(TodayCard card) {
        Objects.requireNonNull(card, "card");
        synchronized (cards) {
            cards.put(Objects.requireNonNull(card.key(), "key"), card);
        }
        listeners.forEach(Runnable::run);
        return this;
    }

    /** In the order of their registration. */
    public List<TodayCard> all() {
        synchronized (cards) {
            return new ArrayList<>(cards.values());
        }
    }

    /** Called after each registration, on the thread that registers. */
    public Subscription onChange(Runnable listener) {
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }
}
