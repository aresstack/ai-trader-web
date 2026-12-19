package com.aresstack.aitrader.analysis.drawing;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Volatile store for tests and sessions without a data directory. */
public final class InMemoryDrawingStore implements DrawingStore {
    private final Map<DrawingScope, List<Drawing>> drawings = new ConcurrentHashMap<>();

    @Override public List<Drawing> load(DrawingScope scope) {
        return drawings.getOrDefault(scope, List.of());
    }

    @Override public void save(DrawingScope scope, List<Drawing> values) {
        if (values.isEmpty()) drawings.remove(scope);
        else drawings.put(scope, List.copyOf(values));
    }
}
