package com.aresstack.aitrader.domain.school;

import java.util.List;
import java.util.Objects;

/**
 * An answer to "How do I …?".
 *
 * @param question the question as a user types it
 * @param also     other words for it
 * @param window   the window it is about, or empty
 * @param steps    how an advisor shows it; empty when there is nothing to show
 * @param lesson   id of the lesson that goes deeper, or empty
 */
public record HowTo(String id, String question, List<String> also, String window, String answer, List<LessonStep> steps, String lesson) {
    public HowTo {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(question, "question");
        also = List.copyOf(also);
        window = Objects.requireNonNullElse(window, "");
        answer = Objects.requireNonNullElse(answer, "");
        steps = List.copyOf(steps);
        lesson = Objects.requireNonNullElse(lesson, "");
    }
}
