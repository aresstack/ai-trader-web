package com.aresstack.aitrader.domain.ideas;

import java.time.LocalDate;
import java.util.Objects;

/**
 * A date inside the holding time that can move the price.
 *
 * @param critical whether one should know it before buying, e.g. a quarterly report
 */
public record IdeaDate(LocalDate day, String title, boolean critical) {
    public IdeaDate {
        Objects.requireNonNull(day, "day");
        if (title == null || title.isBlank()) throw new IllegalArgumentException("A date needs a title.");
        title = title.strip();
    }
}
