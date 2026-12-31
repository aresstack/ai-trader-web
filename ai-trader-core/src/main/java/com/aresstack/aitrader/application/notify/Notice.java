package com.aresstack.aitrader.application.notify;

import com.aresstack.aitrader.domain.Instrument;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Something the user should learn about now, wherever they are working in the program: an alarm went off, a
 * practice order was filled, a report is ready, a data source stopped answering.
 *
 * @param id         names the occasion; a later notice with the same id replaces the earlier one
 * @param kind       what sort of thing happened; decides sound and place of the notice
 * @param title      one short line, e.g. "Demo Industrie AG über 50,00"
 * @param text       what else there is to say, may be empty; an empty line in it begins a paragraph
 * @param instrument the security it is about, or null
 * @param time       when it happened
 * @param open       brings the place on screen the notice is about, or null when there is none
 * @param move       where the price went, heard in the sound; {@link Move#NONE} when it is about no price
 * @param spoken     what an advisor says aloud about it, in whole sentences; empty when nothing is said
 * @param actions    what the user can do about it right in the notice, the usual one first; mostly none
 * @param lines      what it is about one by one, where that is several things; {@code text} says the same in one piece
 */
public record Notice(String id, Kind kind, String title, String text, Instrument instrument, Instant time, Runnable open,
                     Move move, String spoken, List<Action> actions, List<Line> lines) {
    public enum Kind {
        /** A condition the user set has come true. */
        ALARM,
        /** An order was filled, changed or cancelled. */
        ORDER,
        /** A headline or a date the user asked to be told about. */
        NEWS,
        /** Something prepared for the user is ready, e.g. an advisor's report. */
        REPORT,
        /** Something does not work and the user can do something about it. */
        PROBLEM,
        /** Good to know, nothing to do. */
        INFO
    }

    /** Where the price went that a notice is about. */
    public enum Move { UP, DOWN, NONE }

    /**
     * Something to do about a notice, offered as a small button in it. Pressing it settles the notice.
     *
     * @param label   one word, e.g. "Rückgängig"
     * @param run     what happens; null when there are choices
     * @param choices what the button offers in a small menu instead of acting at once, e.g. "Später" with several times
     */
    public record Action(String label, Runnable run, List<Action> choices) {
        public Action {
            label = label == null ? "" : label.strip();
            if (label.isEmpty()) throw new IllegalArgumentException("Eine Handlung braucht einen Namen.");
            choices = choices == null ? List.of() : List.copyOf(choices);
            if (run == null && choices.isEmpty()) throw new IllegalArgumentException("„" + label + "“ tut nichts.");
        }

        public static Action of(String label, Runnable run) {
            return new Action(label, run, List.of());
        }

        /** A button with a small menu. */
        public static Action menu(String label, Action... choices) {
            return new Action(label, null, List.of(choices));
        }
    }

    /**
     * One of several things a notice is about, on a line of its own.
     *
     * @param text what stands there, e.g. "Demo Industrie AG −5,2 %, 14:32 Uhr"
     * @param open goes there, or null when there is nowhere to go. That does not settle the notice: whoever told it says
     *             what is left
     */
    public record Line(String text, Runnable open) {
        public Line {
            text = text == null ? "" : text.strip();
        }
    }

    public Notice {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(time, "time");
        title = title == null ? "" : title.strip();
        text = text == null ? "" : text.strip();
        move = move == null ? Move.NONE : move;
        spoken = spoken == null ? "" : spoken.strip();
        actions = actions == null ? List.of() : List.copyOf(actions);
        lines = lines == null ? List.of() : List.copyOf(lines);
        if (title.isEmpty()) throw new IllegalArgumentException("Eine Meldung braucht eine Überschrift.");
    }

    public Notice(String id, Kind kind, String title, String text, Instrument instrument, Instant time, Runnable open) {
        this(id, kind, title, text, instrument, time, open, Move.NONE, "", List.of(), List.of());
    }

    public Notice(String id, Kind kind, String title, String text, Instant time) {
        this(id, kind, title, text, null, time, null);
    }

    /** The same notice, read aloud with these words where the user wants announcements. */
    public Notice saying(String sentences) {
        return new Notice(id, kind, title, text, instrument, time, open, move, sentences, actions, lines);
    }

    /** The same notice once more is known about it: this is what there is to say now. */
    public Notice reading(String words) {
        return new Notice(id, kind, title, words, instrument, time, open, move, spoken, actions, List.of());
    }

    /** The same notice about a price that went up or down. */
    public Notice moving(Move where) {
        return new Notice(id, kind, title, text, instrument, time, open, where, spoken, actions, lines);
    }

    /** The same notice with something to do about it. */
    public Notice offering(Action... offered) {
        return new Notice(id, kind, title, text, instrument, time, open, move, spoken, List.of(offered), lines);
    }

    /** The same notice about several things, each on a line of its own that leads to it. */
    public Notice about(List<Line> several) {
        // Each apart from the next, for whoever can only show words: a line too long for its place goes on in the one below it.
        String words = several.stream().map(Line::text).collect(Collectors.joining("\n\n"));
        return new Notice(id, kind, title, words, instrument, time, open, move, spoken, actions, several);
    }
}
