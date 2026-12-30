package com.aresstack.aitrader.domain.ideas;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Almost an idea: it becomes one when the price does something nameable first.
 *
 * @param above    whether the price has to rise above the mark, or to fall below it
 * @param mark     the price that decides
 * @param atClose  whether the daily close decides, or the first touch
 * @param summary  what makes the security interesting, in one sentence
 * @param levels   entry, stop and target once the condition is met; {@code null} when they depend on how it is met
 * @param price    newest known price
 * @param session  day of that price
 * @param sources  ids of the idea sources that found it
 */
public record WatchIdea(IdeaSecurity security, boolean above, BigDecimal mark, boolean atClose, String summary, List<IdeaReason> reasons,
                        PriceLevels levels, BigDecimal price, LocalDate session, List<String> sources, int points) {
    public WatchIdea {
        Objects.requireNonNull(security, "security");
        Objects.requireNonNull(mark, "mark");
        Objects.requireNonNull(price, "price");
        Objects.requireNonNull(session, "session");
        reasons = List.copyOf(reasons);
        sources = List.copyOf(sources);
        summary = summary == null || summary.isBlank() ? (reasons.isEmpty() ? "" : reasons.get(0).text()) : summary.strip();
    }

    public Optional<PriceLevels> then() {
        return Optional.ofNullable(levels);
    }

    /** How far the price still has to go, in percent of the price; always positive. */
    public double distancePercent() {
        return Math.abs(mark.doubleValue() - price.doubleValue()) / price.doubleValue() * 100;
    }
}
