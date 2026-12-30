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
 */
public record ReplayRecord(ReplayExercise exercise, int round, Instant playedAt, String courseId, String name, LocalDate day,
                           ReplayResult result) {
    public ReplayRecord {
        Objects.requireNonNull(exercise, "exercise");
        Objects.requireNonNull(playedAt, "playedAt");
        Objects.requireNonNull(courseId, "courseId");
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(result, "result");
        name = name == null ? "" : name;
    }

    /** @param played a case that is over */
    public static ReplayRecord of(int round, Instant playedAt, ReplaySnapshot played) {
        ReplayReveal reveal = played.reveal();
        return new ReplayRecord(played.exercise(), round, playedAt, reveal.courseId(), reveal.name(), reveal.days().get(played.first(0)), reveal.result());
    }

    /** Names the case, see {@link ReplayCase#key()}. */
    public String key() {
        return courseId + "@" + day;
    }
}
