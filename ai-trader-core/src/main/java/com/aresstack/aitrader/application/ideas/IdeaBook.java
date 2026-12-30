package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.Dislike;
import com.aresstack.aitrader.domain.ideas.IdeaEntry;
import com.aresstack.aitrader.domain.ideas.IdeaOutcome;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.ideas.TradeIdea;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.UnaryOperator;

/**
 * The honest balance: every idea is written down when it comes up and followed to its target, its stop or its
 * end, whether anybody bought it or not. Nothing is ever deleted or reworded.
 */
public final class IdeaBook {
    private final IdeaStore store;
    private final Clock clock;

    public IdeaBook(IdeaStore store, Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** Newest first. */
    public List<IdeaEntry> entries() {
        return store.entries();
    }

    public Optional<IdeaEntry> entry(String id) {
        return entries().stream().filter(entry -> entry.idea().id().equals(id)).findFirst();
    }

    /** The newest idea about a security, by its ISIN, ticker or name. */
    public Optional<IdeaEntry> about(String security) {
        return entries().stream().filter(entry -> entry.idea().security().named(security)).findFirst();
    }

    public Optional<IdeaEntry> open(IdeaSecurity security) {
        return entries().stream().filter(entry -> entry.open() && entry.idea().security().same(security)).findFirst();
    }

    /** Writes an idea down; false when the same one is open already. */
    public boolean write(TradeIdea idea) {
        return store.add(IdeaEntry.open(idea));
    }

    /** An id no idea has yet: the security, the day and the direction, readable in a log but never shown. */
    String newId(TradeIdea.Key key) {
        String base = key.security().key() + "-" + key.day().toString().replace("-", "") + (key.direction().sign() > 0 ? "-l" : "-s");
        String id = base;
        for (int n = 2; entry(id).isPresent(); n++) id = base + "-" + n;
        return id;
    }

    /**
     * Brings every running idea up to the newest prices.
     *
     * @return the ideas that ended by it
     */
    public List<IdeaEntry> follow(IdeaMarkets markets, IdeaFacts facts) {
        Map<String, List<DailyBar>> indexes = new HashMap<>();
        Map<String, Optional<Double>> euros = new HashMap<>();
        Map<String, IdeaOutcome> news = new HashMap<>();
        for (IdeaEntry entry : entries()) {
            if (!entry.open()) continue;
            if (Thread.currentThread().isInterrupted()) break;
            IdeaSecurity security = entry.idea().security();
            Optional<IdeaMarkets.Bars> bars = markets.bars(security);
            if (bars.isEmpty() || bars.get().days().isEmpty()) continue;
            IdeaStock stock = IdeaStock.of(security, bars.get().days(), bars.get().homeVolume(), clock.instant());
            IdeaOutcome next = IdeaFollower.follow(entry.idea(), stock, indexes.computeIfAbsent(security.market(), markets::index),
                    IdeaFollower.COSTS_PERCENT, euros.computeIfAbsent(security.currency(), currency -> Optional.ofNullable(euros(facts, currency))).orElse(null));
            if (!next.equals(entry.outcome())) news.put(entry.idea().id(), next);
        }
        return settle(news);
    }

    /** Looking at the prices took a while; what the user has decided about an idea meanwhile stays. */
    private synchronized List<IdeaEntry> settle(Map<String, IdeaOutcome> news) {
        List<IdeaEntry> ended = new ArrayList<>();
        if (news.isEmpty()) return ended;
        for (IdeaEntry entry : entries()) {
            IdeaOutcome next = news.get(entry.idea().id());
            if (next == null) continue;
            IdeaEntry updated = entry.with(next);
            store.update(updated);
            if (next.closed()) ended.add(updated);
        }
        return ended;
    }

    private static Double euros(IdeaFacts facts, String currency) {
        OptionalDouble known = facts.euros(currency);
        return known.isPresent() ? known.getAsDouble() : null;
    }

    public Optional<IdeaEntry> putAside(String id, Dislike reason) {
        return change(id, entry -> entry.aside(reason, clock.instant()));
    }

    public Optional<IdeaEntry> showAgain(String id) {
        return change(id, IdeaEntry::shownAgain);
    }

    private synchronized Optional<IdeaEntry> change(String id, UnaryOperator<IdeaEntry> change) {
        Optional<IdeaEntry> changed = entry(id).map(change);
        changed.ifPresent(store::update);
        return changed;
    }
}
