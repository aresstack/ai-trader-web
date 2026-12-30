package com.aresstack.aitrader.application.advisors;

import com.aresstack.aitrader.application.tools.DeskTool;
import com.aresstack.aitrader.application.tools.DeskToolbox;
import com.aresstack.aitrader.application.tools.ToolOffer;
import com.aresstack.aitrader.application.tools.ToolTopic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Chooses for every answer which of the desk's tools an advisor's model has at once. With all of them it would read pages
 * of descriptions at every step: that costs time and money, and a small model then picks the wrong one more often.
 *
 * <p>It gets the tools its brief names, those of its own field, those the conversation worked with before, and those the
 * user's words point to. Any other topic it opens itself, see {@link ToolOffer}.</p>
 */
public final class AdvisorTools {
    /** So many topics the words of a question open at most. */
    private static final int BY_WORDS = 3;
    /** So many topics the conversation worked with last stay open. */
    private static final int REMEMBERED = 2;
    /** So much of the end of the advisor's last answer counts: "Ja, mach das" is about what was offered there. */
    private static final int LAST_WORDS = 400;
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9]*(?:_[a-z0-9]+)+");

    private static final Map<String, List<String>> FIELDS = Map.of(
            Advisor.POLITICS, List.of("world"),
            Advisor.TRADE, List.of("plan"),
            Advisor.RESEARCH, List.of("python", "evidence"));

    private final Supplier<DeskToolbox> toolbox;
    private final Predicate<DeskTool> meant;
    /** Advisor id to the topics its conversation worked with, the last one first. */
    private final Map<String, List<String>> remembered = new ConcurrentHashMap<>();

    /**
     * @param toolbox the desk's tools; may give null while there are none
     * @param meant   which of them are for the advisors' models at all
     */
    public AdvisorTools(Supplier<DeskToolbox> toolbox, Predicate<DeskTool> meant) {
        this.toolbox = toolbox;
        this.meant = meant;
    }

    /** What this advisor's model is offered for this answer. */
    public ToolOffer offer(AdvisorModel.Request request) {
        DeskToolbox desk = toolbox.get();
        if (desk == null) return ToolOffer.everything(List.of());
        List<ToolTopic> topics = desk.topics();
        String advisor = request.advisorId();
        if (request.turns().size() <= 1) remembered.remove(advisor);
        Set<String> open = new LinkedHashSet<>(FIELDS.getOrDefault(advisor, List.of()));
        open.addAll(remembered.getOrDefault(advisor, List.of()));
        open.addAll(byWords(topics, request.turns()));
        return new ToolOffer(desk.tools().stream().filter(meant).toList(), topics, named(request.brief()), open, topic -> remember(advisor, topic));
    }

    /** The topics of the tools the brief names: what an advisor is told to use has to be there. */
    private static Set<String> named(String brief) {
        Set<String> topics = new LinkedHashSet<>();
        Matcher names = NAME.matcher(brief);
        while (names.find()) topics.add(ToolTopic.of(names.group()));
        return topics;
    }

    /** What the user's last words are about, and the end of the answer before them. */
    private static List<String> byWords(List<ToolTopic> topics, List<AdvisorModel.Turn> turns) {
        String asked = "";
        String before = "";
        for (AdvisorModel.Turn turn : turns) {
            if (turn.user()) asked = turn.text();
            else before = turn.text().substring(Math.max(0, turn.text().length() - LAST_WORDS));
        }
        Map<String, Integer> hits = new HashMap<>();
        for (ToolTopic topic : topics) hits.put(topic.id(), 2 * topic.meant(asked) + topic.meant(before));
        return topics.stream().map(ToolTopic::id).filter(id -> hits.get(id) > 0)
                .sorted(Comparator.comparingInt((String id) -> hits.get(id)).reversed()).limit(BY_WORDS).toList();
    }

    private void remember(String advisor, String topic) {
        remembered.compute(advisor, (id, before) -> {
            List<String> now = new ArrayList<>(List.of(topic));
            if (before != null) before.stream().filter(one -> !one.equals(topic)).limit(REMEMBERED - 1L).forEach(now::add);
            return now;
        });
    }
}
