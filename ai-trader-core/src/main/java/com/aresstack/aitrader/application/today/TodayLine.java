package com.aresstack.aitrader.application.today;

import java.util.List;
import java.util.Objects;

/**
 * One line of a card, ready to read: whoever shows it works nothing out.
 *
 * @param key    names the line inside its card, stable while its figures change
 * @param lead   what stands before the text, e.g. a time of day; empty for none
 * @param text   what the line is about: a name, a headline
 * @param note   the reason or an addition in half a sentence; empty for none
 * @param value  the figure of the line, e.g. a price; empty for none
 * @param change its change, e.g. "+1,20 %"; empty for none
 * @param trend  how the change is to be read
 * @param course the course of the day behind the figure; null for none
 * @param detail what the tooltip adds; empty for none
 * @param past   the line is over, e.g. a date of this morning, and steps back
 * @param own    it concerns a security the user holds or watches
 * @param target where it leads; null when the title of the card is the only way
 */
public record TodayLine(String key, String lead, String text, String note, String value, String change, Trend trend,
                        Course course, String detail, boolean past, boolean own, TodayTarget target) {
    /** Whether a change is a price move, and in which direction. Only a price move is green or red. */
    public enum Trend {
        UP, DOWN, FLAT,
        /** No price move, e.g. a yield. */
        NONE;

        /** The trend of a change in percent; what rounds to nothing is flat. */
        public static Trend of(double percent) {
            return percent >= 0.005 ? UP : percent <= -0.005 ? DOWN : FLAT;
        }

        /** Above zero for up, below for down, zero otherwise. */
        public int direction() {
            return this == UP ? 1 : this == DOWN ? -1 : 0;
        }
    }

    /**
     * The course of a day or week.
     *
     * @param places    how far through the span each value was made, 0 to 1; as many as values
     * @param values    prices, oldest first
     * @param reference the price the change is measured against; null when unknown
     */
    public record Course(List<Double> places, List<Double> values, Double reference) {
        public Course {
            places = List.copyOf(places);
            values = List.copyOf(values);
            if (places.size() != values.size()) throw new IllegalArgumentException("As many places as values are needed.");
        }
    }

    public TodayLine {
        Objects.requireNonNull(key, "key");
        lead = text(lead);
        text = text(text);
        note = text(note);
        value = text(value);
        change = text(change);
        trend = trend == null ? Trend.NONE : trend;
        detail = text(detail);
    }

    public static TodayLine of(String key, String text) {
        return new TodayLine(key, "", text, "", "", "", Trend.NONE, null, "", false, false, null);
    }

    public TodayLine lead(String words) {
        return new TodayLine(key, words, text, note, value, change, trend, course, detail, past, own, target);
    }

    public TodayLine note(String words) {
        return new TodayLine(key, lead, text, words, value, change, trend, course, detail, past, own, target);
    }

    public TodayLine value(String figure) {
        return new TodayLine(key, lead, text, note, figure, change, trend, course, detail, past, own, target);
    }

    public TodayLine change(String figure, Trend how) {
        return new TodayLine(key, lead, text, note, value, figure, how, course, detail, past, own, target);
    }

    public TodayLine course(Course drawn) {
        return new TodayLine(key, lead, text, note, value, change, trend, drawn, detail, past, own, target);
    }

    public TodayLine detail(String words) {
        return new TodayLine(key, lead, text, note, value, change, trend, course, words, past, own, target);
    }

    public TodayLine past(boolean over) {
        return new TodayLine(key, lead, text, note, value, change, trend, course, detail, over, own, target);
    }

    public TodayLine own(boolean mine) {
        return new TodayLine(key, lead, text, note, value, change, trend, course, detail, past, mine, target);
    }

    public TodayLine to(TodayTarget where) {
        return new TodayLine(key, lead, text, note, value, change, trend, course, detail, past, own, where);
    }

    private static String text(String words) {
        return words == null ? "" : words;
    }
}
