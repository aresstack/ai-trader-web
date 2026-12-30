package com.aresstack.aitrader.application.tools;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** The tools the desk currently offers, in the order they were registered, and what each group of them is about. */
public final class DeskToolbox {
    private final Map<String, DeskTool> tools = new LinkedHashMap<>();
    private final Map<String, ToolTopic> topics = new LinkedHashMap<>();
    private final Discretion discretion = new Discretion();

    /** What no tool of this box says, whoever wrote the tool. */
    public Discretion discretion() {
        return discretion;
    }

    /** Adds a tool; a second tool of the same name is a programming error. */
    public synchronized DeskToolbox register(DeskTool tool) {
        if (tools.putIfAbsent(tool.name(), discretion.over(tool)) != null) {
            throw new IllegalArgumentException("Tool registered twice: " + tool.name());
        }
        return this;
    }

    /** Says what the tools whose names begin with this word are about; said twice, the second adds to the first. */
    public synchronized DeskToolbox topic(ToolTopic topic) {
        topics.merge(topic.id(), topic, ToolTopic::and);
        return this;
    }

    /** What the tools are about, in the order of the first tool of each topic. One nobody described is told by its tools. */
    public synchronized List<ToolTopic> topics() {
        Map<String, List<DeskTool>> groups = new LinkedHashMap<>();
        for (DeskTool tool : tools.values()) groups.computeIfAbsent(ToolTopic.of(tool.name()), id -> new ArrayList<>()).add(tool);
        List<ToolTopic> all = new ArrayList<>();
        groups.forEach((id, group) -> {
            ToolTopic said = topics.get(id);
            all.add(said == null ? new ToolTopic(id, firstSentence(group.get(0)), "", List.of(id)) : said);
        });
        return all;
    }

    /** The topics of tools nobody described: a model has to guess what they are for, and no word of the user opens them. */
    public synchronized List<String> undescribed() {
        return tools.values().stream().map(tool -> ToolTopic.of(tool.name())).distinct().filter(id -> !topics.containsKey(id)).toList();
    }

    private static String firstSentence(DeskTool tool) {
        String text = tool.description().strip();
        int end = text.indexOf(". ");
        return end < 0 ? text : text.substring(0, end + 1);
    }

    public synchronized List<DeskTool> tools() {
        return new ArrayList<>(tools.values());
    }

    public synchronized Optional<DeskTool> find(String name) {
        return Optional.ofNullable(tools.get(name));
    }
}
