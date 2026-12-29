package com.aresstack.aitrader.application.advisors;

import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Which part of a long conversation counts as the one that is running. A conversation with an advisor never
 * ends, so neither the model nor the window gets all of it: both start with the last day something was written.
 * A conversation that went on over midnight keeps its thread: what was said shortly before belongs to it.
 */
public final class AdvisorContext {
    /** A silence longer than this before midnight separates yesterday's conversation from today's. */
    static final Duration PAUSE = Duration.ofHours(3);

    private AdvisorContext() {
    }

    /**
     * Where the running conversation begins: the first message of the last day something was written, or earlier
     * while the messages before it follow each other without a long silence.
     *
     * @param conversation one advisor's messages, oldest first
     * @return index of the first message of the running part; 0 for an empty conversation
     */
    public static int start(List<AdvisorMessage> conversation, ZoneId zone) {
        if (conversation.isEmpty()) return 0;
        LocalDate lastDay = day(conversation.get(conversation.size() - 1), zone);
        int start = conversation.size() - 1;
        while (start > 0 && day(conversation.get(start - 1), zone).equals(lastDay)) start--;
        while (start > 0 && Duration.between(conversation.get(start - 1).time(), conversation.get(start).time())
                .compareTo(PAUSE) < 0) start--;
        return start;
    }

    /** The running part of the conversation, see {@link #start}. */
    public static List<AdvisorMessage> running(List<AdvisorMessage> conversation, ZoneId zone) {
        return conversation.subList(start(conversation, zone), conversation.size());
    }

    /** The conversation day by day, oldest day first. */
    public static Map<LocalDate, List<AdvisorMessage>> days(List<AdvisorMessage> conversation, ZoneId zone) {
        Map<LocalDate, List<AdvisorMessage>> days = new LinkedHashMap<>();
        for (AdvisorMessage message : conversation) {
            days.computeIfAbsent(day(message, zone), day -> new ArrayList<>()).add(message);
        }
        return days;
    }

    public static LocalDate day(AdvisorMessage message, ZoneId zone) {
        return message.time().atZone(zone).toLocalDate();
    }
}
