package com.aresstack.aitrader.application.today;

import java.util.List;

/**
 * What a card shows.
 *
 * @param title    a title that fits this content better than the card's own, e.g. "Nächste Woche"; empty keeps the card's
 * @param sentence the content in one sentence for the head of the page; empty when it has nothing to say there
 * @param head     the figure the card is about, shown larger, e.g. the value of the depot; null for none
 * @param lines    the lines, most important first
 * @param empty    what the card says when it has no line on purpose, e.g. "Heute nichts, was sich aufdrängt"; empty
 *                 text means that a card without lines does not appear
 * @param pending  something of it is still being fetched
 */
public record TodayContent(String title, String sentence, TodayLine head, List<TodayLine> lines, String empty, boolean pending) {
    /** Nothing to show: the card does not appear. */
    public static final TodayContent NOTHING = new TodayContent("", "", null, List.of(), "", false);
    /** Nothing to show yet, the first answers are on their way. */
    public static final TodayContent PENDING = NOTHING.pending(true);

    public TodayContent {
        title = title == null ? "" : title;
        sentence = sentence == null ? "" : sentence;
        lines = lines == null ? List.of() : List.copyOf(lines);
        empty = empty == null ? "" : empty;
    }

    public static TodayContent of(List<TodayLine> lines) {
        return new TodayContent("", "", null, lines, "", false);
    }

    /** A card that has looked and found nothing worth a line, and says so. */
    public static TodayContent nothing(String words) {
        return new TodayContent("", "", null, List.of(), words, false);
    }

    public TodayContent titled(String words) {
        return new TodayContent(words, sentence, head, lines, empty, pending);
    }

    public TodayContent sentence(String words) {
        return new TodayContent(title, words, head, lines, empty, pending);
    }

    public TodayContent head(TodayLine figure) {
        return new TodayContent(title, sentence, figure, lines, empty, pending);
    }

    public TodayContent pending(boolean more) {
        return new TodayContent(title, sentence, head, lines, empty, more);
    }

    /** Whether there is anything to see: a line, a figure or the statement that there is nothing. */
    public boolean visible() {
        return head != null || !lines.isEmpty() || !empty.isEmpty();
    }
}
