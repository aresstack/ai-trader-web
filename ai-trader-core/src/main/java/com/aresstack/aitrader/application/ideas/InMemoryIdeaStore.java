package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaEntry;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** An idea book that lasts as long as the program runs: for tests, and when the store on disk cannot be opened. */
public final class InMemoryIdeaStore implements IdeaStore {
    private final Map<String, IdeaEntry> entries = new LinkedHashMap<>();
    private final Map<String, Object> values = new HashMap<>();

    @Override public synchronized List<IdeaEntry> entries() {
        List<IdeaEntry> all = new ArrayList<>(entries.values());
        all.sort(Comparator.comparing((IdeaEntry entry) -> entry.idea().createdAt()).reversed());
        return all;
    }

    @Override public synchronized boolean add(IdeaEntry entry) {
        boolean open = entries.values().stream().anyMatch(known -> known.open() && known.idea().openKey().equals(entry.idea().openKey()));
        if (open && entry.open() || entries.containsKey(entry.idea().id())) return false;
        entries.put(entry.idea().id(), entry);
        return true;
    }

    @Override public synchronized void update(IdeaEntry entry) {
        IdeaEntry known = entries.get(entry.idea().id());
        if (known != null) entries.put(entry.idea().id(), new IdeaEntry(known.idea(), entry.outcome(), entry.dislike(), entry.dislikedAt()));
    }

    @Override public synchronized <T> Optional<T> value(String name, Class<T> type) {
        return Optional.ofNullable(values.get(name)).filter(type::isInstance).map(type::cast);
    }

    @Override public synchronized void value(String name, Object value) {
        if (value == null) values.remove(name);
        else values.put(name, value);
    }
}
