package com.aresstack.aitrader.application.tools;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.stream.Stream;

/**
 * What a group of tools is about, e.g. the chart. The first word of a tool's name says which group it belongs to:
 * {@code chart_draw} is part of {@code chart}. A model gets the tools of a topic when the conversation turns to it, so it
 * does not read through all of them at every step, see {@link ToolOffer}.
 *
 * <p>Whoever adds tools describes their topic beside them, with {@link DeskToolbox#topic}. That is also the place for
 * sentences on how to work with them; the advisors' general instructions stay short.</p>
 *
 * @param id    the first word of its tools' names
 * @param about what its tools are good for, in a few words; a model chooses the topic by it
 * @param guide how to work with them, said to the advisor in German when the topic is open; empty when the tools say it all
 * @param words German words by which the user shows that it is about this topic. One of up to three letters has to stand
 *              alone, a longer one also counts inside another word: {@code muster} in Umkehrmuster. With an equals sign
 *              before it a longer one has to stand alone too: {@code =schein} is not in wahrscheinlich. Several words in
 *              a row are one, e.g. {@code wie oft}
 */
public record ToolTopic(String id, String about, String guide, List<String> words) {
    private static final int STANDS_ALONE = 3;
    /** Before a longer word that has to stand alone. */
    private static final String ALONE = "=";

    public ToolTopic {
        Objects.requireNonNull(id, "id");
        if (!id.matches("[a-z][a-z0-9]{0,24}")) throw new IllegalArgumentException("Invalid topic: " + id);
        about = about == null ? "" : about.strip();
        guide = guide == null ? "" : guide.strip();
        words = words == null ? List.of() : words.stream().map(ToolTopic::word).filter(word -> !word.isBlank()).distinct().toList();
    }

    public static ToolTopic of(String id, String about, String guide, String... words) {
        return new ToolTopic(id, about, guide, List.of(words));
    }

    /** The topic a tool belongs to. */
    public static String of(String tool) {
        int end = tool.indexOf('_');
        return end < 0 ? tool : tool.substring(0, end);
    }

    /** How many of the topic's words the text contains. */
    public int meant(String text) {
        String said = " " + plain(text) + " ";
        return (int) words.stream().filter(word -> said.contains(word.startsWith(ALONE) ? " " + word.substring(1) + " " : word)).count();
    }

    private static String word(String given) {
        String word = plain(given);
        return word.isEmpty() || word.length() > STANDS_ALONE && !given.strip().startsWith(ALONE) ? word : ALONE + word;
    }

    /** This topic with what somebody else says about it added, when two features have tools for it. */
    ToolTopic and(ToolTopic more) {
        return new ToolTopic(id, joined(about, more.about, "; "), joined(guide, more.guide, " "), Stream.concat(words.stream(), more.words.stream()).toList());
    }

    private static String joined(String first, String second, String between) {
        return first.isEmpty() || second.isEmpty() ? first + second : first + between + second;
    }

    /** Lower case, and one space for everything that is neither a letter nor a digit. */
    private static String plain(String text) {
        return text == null ? "" : text.toLowerCase(Locale.GERMAN).replaceAll("[^\\p{L}\\p{N}]+", " ").strip();
    }
}
