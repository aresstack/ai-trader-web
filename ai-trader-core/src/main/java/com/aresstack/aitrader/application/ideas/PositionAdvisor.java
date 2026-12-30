package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.HeldPosition;
import com.aresstack.aitrader.domain.ideas.IdeaDate;
import com.aresstack.aitrader.domain.ideas.IdeaReason;
import com.aresstack.aitrader.domain.ideas.PositionAdvice;

import java.util.List;
import java.util.Optional;

/** Says of a position whether to let it run, to raise its stop, to take part of the gain or to get out. */
@FunctionalInterface
public interface PositionAdvisor {
    /** @param stock the security with its prices; empty when none are known, the advice then says so */
    PositionAdvice advise(HeldPosition position, Optional<IdeaStock> stock, List<IdeaDate> dates);

    /** Whether the advice already says in its own words what an idea source says of the same share. */
    default boolean says(IdeaReason reason) {
        return false;
    }
}
