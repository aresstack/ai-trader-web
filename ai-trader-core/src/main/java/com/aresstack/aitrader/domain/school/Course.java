package com.aresstack.aitrader.domain.school;

import java.util.List;
import java.util.Objects;

/**
 * Lessons that belong together, in the order they are best taken.
 *
 * @param audience one sentence on whom the course helps
 */
public record Course(String id, String title, String audience, List<String> lessons) {
    public Course {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(title, "title");
        audience = Objects.requireNonNullElse(audience, "");
        lessons = List.copyOf(lessons);
    }
}
