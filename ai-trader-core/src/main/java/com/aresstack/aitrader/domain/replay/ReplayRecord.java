package com.aresstack.aitrader.domain.replay;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * What is kept of a case once it is over. The figures are those of {@link ReplayResult}.
 *
 * @param round    which round of this exercise it belongs to, counted from 1
 * @param playedAt when the user played it
 * @param courseId the security, so that the same moment is not asked about again soon
 * @param day      the day asked about
 * @param answer   what was said where a name was asked for; null in all other exercises and for results from before it was kept
 */
public record ReplayRecord(ReplayExercise exercise, int round, Instant playedAt, String courseId, String name, LocalDate day,
                           ReplayResult result, Answer answer) {
    /**
     * An answer beside the right one, by the ids of {@link ReplayChoice}.
     *
     * @param label the right one as the user reads it
     */
    public record Answer(String given, String right, String label) {
        public Answer {
            Objects.requireNonNull(given, "given");
            Objects.requireNonNull(right, "right");
            label = label == null ? "" : label;
        }

        public boolean correct() {
            return given.equals(right);
        }
    }

    public ReplayRecord {
        Objects.requireNonNull(exercise, "exercise");
        Objects.requireNonNull(playedAt, "playedAt");
        Objects.requireNonNull(courseId, "courseId");
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(result, "result");
        name = name == null ? "" : name;
    }

    /** The record of a case in which nothing was to be named. */
    public ReplayRecord(ReplayExercise exercise, int round, Instant playedAt, String courseId, String name, LocalDate day, ReplayResult result) {
        this(exercise, round, playedAt, courseId, name, day, result, null);
    }

    /** @param played a case that is over */
    public static ReplayRecord of(int round, Instant playedAt, ReplaySnapshot played) {
        ReplayReveal reveal = played.reveal();
        Answer answer = played.exercise().play() == ReplayExercise.Play.NAME && reveal.answer() != null
                ? new Answer(played.chosen(), reveal.answer().id(), reveal.answer().label()) : null;
        return new ReplayRecord(played.exercise(), round, playedAt, reveal.courseId(), reveal.name(), reveal.days().get(played.first(0)), reveal.result(), answer);
    }

    /** Names the case, see {@link ReplayCase#key()}. */
    public String key() {
        return courseId + "@" + day;
    }
}
