package com.aresstack.aitrader.application.advisors;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Lets an advisor look up what was said earlier. Its model gets only the running part of the conversation, see
 * {@link AdvisorContext}; when the user refers to something older, the advisor reads it here instead of guessing.
 */
public final class AdvisorHistory {
    /** Longest text returned at once, so one look into the past does not crowd out the conversation. */
    static final int ROOM = 16_000;
    private static final int ROOM_PER_MESSAGE = 2_000;
    private static final int MOST_FOUND = 30;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm", Locale.GERMANY);

    private AdvisorHistory() {
    }

    /**
     * @param conversation one advisor's messages, oldest first
     * @param day          the day to read as {@code 2026-12-24}; null or blank for none
     * @param search       words that all have to stand in a message; null or blank for none
     * @return with a day, what was said on it; with words, the messages that hold them, newest first; with
     *         neither, the days of the conversation and what was said on the last day before the running part
     */
    public static String read(List<AdvisorMessage> conversation, ZoneId zone, String day, String search) {
        Map<LocalDate, List<AdvisorMessage>> days = AdvisorContext.days(conversation, zone);
        boolean searching = search != null && !search.isBlank();
        LocalDate wanted = null;
        if (day != null && !day.isBlank()) {
            try {
                wanted = LocalDate.parse(day.strip());
            } catch (DateTimeParseException unreadable) {
                throw new IllegalArgumentException("Der Tag „" + day + "“ ist kein Datum der Form 2026-12-24.");
            }
        }
        if (searching) return found(wanted == null ? conversation : days.getOrDefault(wanted, List.of()), zone, search);
        if (wanted != null) {
            List<AdvisorMessage> said = days.get(wanted);
            return said == null ? "Am " + wanted + " wurde nichts geschrieben.\n" + overview(days) : lines(said, zone, false);
        }
        int running = AdvisorContext.start(conversation, zone);
        if (running == 0) return "Es gibt nichts Älteres: das laufende Gespräch ist das ganze.";
        LocalDate before = AdvisorContext.day(conversation.get(running - 1), zone);
        List<AdvisorMessage> earlier = conversation.subList(0, running).stream()
                .filter(message -> AdvisorContext.day(message, zone).equals(before)).toList();
        return overview(days) + "\n\nZuletzt davor, am " + before + ":\n" + lines(earlier, zone, false);
    }

    private static String overview(Map<LocalDate, List<AdvisorMessage>> days) {
        if (days.isEmpty()) return "Es wurde noch nichts geschrieben.";
        List<String> list = new ArrayList<>();
        days.forEach((day, said) -> list.add(day + " (" + said.size() + ")"));
        return "Tage mit Nachrichten (Anzahl): " + String.join(", ", list);
    }

    private static String found(List<AdvisorMessage> within, ZoneId zone, String search) {
        String[] words = search.toLowerCase(Locale.ROOT).strip().split("\\s+");
        List<AdvisorMessage> hits = new ArrayList<>();
        for (int index = within.size() - 1; index >= 0 && hits.size() < MOST_FOUND; index--) {
            String text = within.get(index).text().toLowerCase(Locale.ROOT);
            boolean all = true;
            for (String word : words) all &= text.contains(word);
            if (all) hits.add(within.get(index));
        }
        return hits.isEmpty() ? "Nichts gefunden zu „" + search.strip() + "“." : lines(hits, zone, true);
    }

    private static String lines(List<AdvisorMessage> messages, ZoneId zone, boolean withDay) {
        StringBuilder text = new StringBuilder();
        for (AdvisorMessage message : messages) {
            String said = message.text().length() > ROOM_PER_MESSAGE
                    ? message.text().substring(0, ROOM_PER_MESSAGE) + " … (gekürzt)" : message.text();
            String line = (withDay ? AdvisorContext.day(message, zone) + " " : "")
                    + TIME.format(message.time().atZone(zone)) + " "
                    + (message.speaker() == AdvisorMessage.Speaker.USER ? "Nutzer: " : "Berater: ") + said + "\n";
            if (text.length() + line.length() > ROOM) {
                text.append("… (mehr passt nicht auf einmal; frag enger, mit Tag oder Suchwort)\n");
                break;
            }
            text.append(line);
        }
        return text.toString().stripTrailing();
    }
}
