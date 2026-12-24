package com.aresstack.aitrader.application.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The tools the desk currently offers, in the order they were registered. */
public final class DeskToolbox {
    private final Map<String, DeskTool> tools = new LinkedHashMap<>();

    /** Adds a tool; a second tool of the same name is a programming error. */
    public synchronized DeskToolbox register(DeskTool tool) {
        if (tools.putIfAbsent(tool.name(), tool) != null) {
            throw new IllegalArgumentException("Tool registered twice: " + tool.name());
        }
        return this;
    }

    public synchronized List<DeskTool> tools() {
        return new ArrayList<>(tools.values());
    }

    public synchronized Optional<DeskTool> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }
}
