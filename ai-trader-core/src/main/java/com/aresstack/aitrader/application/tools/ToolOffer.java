package com.aresstack.aitrader.application.tools;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;

/**
 * The tools a model has while it writes one answer: those it always needs, those of the topics the conversation is
 * about, and {@link #OPEN}, with which it opens any other topic itself. Ask for {@link #tools()} before every step; what
 * was opened is there from the next one on.
 *
 * <p>The order stays the same as long as it can: first what is always there, then {@link #OPEN}, then the topics in the
 * order they were opened. A service recognises the beginning of a request it has read before, and reads it faster and
 * cheaper.</p>
 */
public final class ToolOffer {
    /** The tool that opens further topics. */
    public static final String OPEN = "tools_open";

    /** The arguments by which the tools for the windows say which one is meant. */
    private static final List<String> WINDOW = List.of("panel", "kind");

    private final List<DeskTool> all;
    private final Map<String, ToolTopic> topics = new LinkedHashMap<>();
    private final Set<String> always = new LinkedHashSet<>();
    private final Set<String> opened = new LinkedHashSet<>();
    private final Consumer<String> used;
    private final DeskTool opener;

    /**
     * @param tools  every tool there is for this model
     * @param topics what they are about, see {@link DeskToolbox#topics()}
     * @param always ids of the topics that are always there
     * @param open   ids of the further topics that are open from the start
     * @param used   hears the id of a topic, other than the ones always there, when the model works with it
     */
    public ToolOffer(List<DeskTool> tools, List<ToolTopic> topics, Collection<String> always, Collection<String> open, Consumer<String> used) {
        this.all = List.copyOf(tools);
        this.used = used;
        for (ToolTopic topic : topics) {
            if (!of(topic.id()).isEmpty()) this.topics.put(topic.id(), topic);
        }
        for (String id : this.topics.keySet()) if (always.contains(id)) this.always.add(id);
        for (String id : open) if (closed(id)) opened.add(id);
        opener = this.always.containsAll(this.topics.keySet()) ? null : opener();
    }

    /** All tools at once, for a model that has only a few. */
    public static ToolOffer everything(List<DeskTool> tools) {
        List<String> ids = tools.stream().map(tool -> ToolTopic.of(tool.name())).distinct().toList();
        return new ToolOffer(tools, ids.stream().map(id -> ToolTopic.of(id, "", "")).toList(), ids, List.of(), id -> { });
    }

    /** What to offer in the next step. */
    public synchronized List<DeskTool> tools() {
        List<DeskTool> now = new ArrayList<>();
        always.forEach(id -> now.addAll(of(id)));
        if (opener != null) now.add(opener);
        opened.forEach(id -> now.addAll(of(id)));
        return now;
    }

    /**
     * What belongs into the model's instructions: that there are more tools than it sees, and how to work with those of
     * the topics open now. Empty when it has them all anyway and there is nothing to say about them.
     */
    public synchronized String guide() {
        List<String> parts = new ArrayList<>();
        if (opener != null) parts.add("In deiner Liste stehen nicht alle deine Werkzeuge: " + OPEN + " öffnet weitere nach Themen. "
                + "Öffne ein Thema von dir aus, sobald die Frage es berührt, und immer, bevor du sagst, dass du etwas nicht kannst, nicht "
                + "siehst oder nicht weißt. Mit dem Nutzer sprichst du darüber nicht.");
        for (String id : all()) {
            String guide = topics.get(id).guide();
            if (!guide.isEmpty()) parts.add(guide);
        }
        return String.join(" ", parts);
    }

    /**
     * Runs a tool by its name, also one whose topic is still closed: a model may know it from earlier in the conversation.
     * Whoever works on a window that has a topic of its own gets its tools along: in a chart one may want to draw.
     *
     * @throws IllegalArgumentException in words for the model when there is no such tool or an argument is missing
     */
    public DeskToolResult call(String name, Map<String, Object> arguments) throws Exception {
        DeskTool tool = find(name).orElseThrow(() -> new IllegalArgumentException(unknown(name)));
        DeskToolResult result = tool.call(arguments);
        String more = tool == opener ? "" : window(arguments);
        return more.isEmpty() || !(result instanceof DeskToolResult.Text words) ? result : DeskToolResult.text(words.text() + "\n\n" + more);
    }

    /** Opens the topic of the window a call was about, e.g. {@code chart-3}, and says so; empty when there is nothing to open. */
    private synchronized String window(Map<String, Object> arguments) {
        for (String argument : WINDOW) {
            String id = arguments.get(argument) instanceof String text ? text.strip().toLowerCase(Locale.ROOT).replaceFirst("-\\d+$", "") : "";
            if (closed(id)) return open(id);
        }
        return "";
    }

    /** What a tool takes, to read what a model sent for it; empty when there is no such tool. */
    public List<DeskTool.Parameter> parameters(String name) {
        if (opener != null && OPEN.equals(name)) return opener.parameters();
        return all.stream().filter(one -> one.name().equals(name)).findFirst().map(DeskTool::parameters).orElse(List.of());
    }

    private synchronized Optional<DeskTool> find(String name) {
        if (opener != null && OPEN.equals(name)) return Optional.of(opener);
        Optional<DeskTool> tool = all.stream().filter(one -> one.name().equals(name)).findFirst();
        tool.map(one -> ToolTopic.of(one.name())).filter(id -> !always.contains(id)).ifPresent(id -> {
            opened.add(id);
            used.accept(id);
        });
        return tool;
    }

    private synchronized String unknown(String name) {
        List<String> near = of(ToolTopic.of(name == null ? "" : name)).stream().map(DeskTool::name).toList();
        return "Das Werkzeug " + name + " gibt es nicht. " + (near.isEmpty() ? opener == null ? "Es gibt: " + String.join(", ", all.stream().map(DeskTool::name).toList()) + "."
                : OPEN + " öffnet weitere nach Themen." : "Meinst du eines davon: " + String.join(", ", near) + "?");
    }

    // ── Opening a topic ────────────────────────────────────────

    private DeskTool opener() {
        StringBuilder list = new StringBuilder();
        for (ToolTopic topic : topics.values()) {
            if (!always.contains(topic.id())) list.append('\n').append(topic.id()).append(": ").append(topic.about());
        }
        return new DeskTool(OPEN, "More tools, sorted by topic. They are not in your list until you open their topic; from your next step on they "
                + "are there, and the answer says how to use them. Open every topic the question touches, several at once if need be, "
                + "and always before you say that you cannot do, see or know something. The topics:" + list,
                List.of(new DeskTool.Parameter("topics", "One topic or several, separated by commas, e.g. "
                        + String.join(", ", topics.keySet().stream().filter(id -> !always.contains(id)).limit(2).toList()) + ".", DeskTool.Kind.TEXT, true)),
                arguments -> DeskToolResult.text(open(String.valueOf(arguments.get("topics")))));
    }

    private synchronized String open(String wanted) {
        List<String> found = new ArrayList<>();
        List<String> unknown = new ArrayList<>();
        for (String part : wanted.split("[,;\\n\\[\\]\"]+")) {
            String word = part.strip().toLowerCase(Locale.ROOT);
            if (word.isEmpty()) continue;
            Optional<String> topic = topic(word);
            if (topic.isEmpty()) unknown.add(part.strip());
            else if (!found.contains(topic.get())) found.add(topic.get());
        }
        List<String> said = new ArrayList<>();
        for (String id : found) {
            if (closed(id)) opened.add(id);
            String guide = topics.get(id).guide();
            said.add("Das Thema " + id + " ist offen, mit " + String.join(", ", of(id).stream().map(DeskTool::name).toList()) + "." + (guide.isEmpty() ? "" : "\n" + guide));
        }
        if (found.isEmpty() || !unknown.isEmpty()) {
            said.add((unknown.isEmpty() ? "Welches Thema?" : "Kein Thema heißt " + String.join(", ", unknown) + ".") + " Es gibt: " + String.join(", ", topics.keySet()) + ".");
        }
        return String.join("\n\n", said);
    }

    /** The topic a model means: by its id, by one of its tools, or by a word that belongs to it. */
    private Optional<String> topic(String word) {
        if (topics.containsKey(word)) return Optional.of(word);
        if (word.indexOf('_') > 0 && topics.containsKey(ToolTopic.of(word))) return Optional.of(ToolTopic.of(word));
        return topics.values().stream().filter(topic -> topic.meant(word) > 0).max(Comparator.comparingInt(topic -> topic.meant(word))).map(ToolTopic::id);
    }

    private boolean closed(String id) {
        return topics.containsKey(id) && !always.contains(id) && !opened.contains(id);
    }

    private List<String> all() {
        List<String> ids = new ArrayList<>(always);
        ids.addAll(opened);
        return ids;
    }

    private List<DeskTool> of(String topic) {
        return all.stream().filter(tool -> ToolTopic.of(tool.name()).equals(topic)).toList();
    }
}
