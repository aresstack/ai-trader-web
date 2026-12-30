package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/**
 * An idea somebody other than the program's rules puts forward, usually an advisor. It goes through the same
 * exclusions and the same count of points as every other candidate.
 *
 * @param author     id of the advisor
 * @param stop       {@code null} leaves it to the planner
 * @param target     {@code null} leaves it to the planner
 * @param reasons    at least one; two of different origin are needed to get through
 * @param lapses     when the idea would be void, in words; may be empty
 */
public record IdeaProposal(String author, IdeaSecurity security, IdeaDirection direction, Horizon horizon, BigDecimal stop, BigDecimal target,
                           List<IdeaReason> reasons, List<IdeaReason> objections, String lapses) {
    /** Source id of everything an advisor enters. */
    public static final String SOURCE = "berater";

    public IdeaProposal {
        if (author == null || author.isBlank()) throw new IllegalArgumentException("A proposal names its author.");
        Objects.requireNonNull(security, "security");
        direction = direction == null ? IdeaDirection.RISING : direction;
        horizon = horizon == null ? Horizon.WEEKS : horizon;
        reasons = List.copyOf(reasons);
        if (reasons.isEmpty()) throw new IllegalArgumentException("A proposal needs a reason.");
        objections = objections == null ? List.of() : List.copyOf(objections);
        lapses = lapses == null ? "" : lapses.strip();
    }
}
