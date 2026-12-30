package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.ideas.IdeaDirection;
import com.aresstack.aitrader.domain.ideas.PriceLevels;

import java.util.Optional;

/** Derives entry, stop and target from the course of the price for ideas whose source names none. */
@FunctionalInterface
public interface IdeaPlanner {
    /** @param lapses when the idea would be void, in words */
    record Plan(PriceLevels levels, String lapses) {
    }

    /** Empty when the prices do not carry a plan, e.g. because the history is too short. */
    Optional<Plan> plan(IdeaStock stock, IdeaDirection direction, Horizon horizon);

    static IdeaPlanner none() {
        return (stock, direction, horizon) -> Optional.empty();
    }
}
