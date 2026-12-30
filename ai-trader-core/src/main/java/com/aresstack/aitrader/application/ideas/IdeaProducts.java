package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.util.List;
import java.util.Optional;

/** Finds products that are really traded and fit an idea. Only reads; nothing in here buys. */
@FunctionalInterface
public interface IdeaProducts {
    /** The share of one idea and what a product on it has to fit. */
    record Wanted(IdeaSecurity security, TypicalProducts.Need need) {
    }

    /**
     * The best product of a kind for each idea. Asks a source and may take a while; all ideas at once, so that
     * they wait together and not one after the other.
     *
     * @return one answer per idea in the same order; empty when nothing fits or nobody can be asked right now, the
     *         typical product is shown then
     */
    List<Optional<IdeaProduct>> find(TraderProfile.Product kind, List<Wanted> wanted);

    static IdeaProducts none() {
        return (kind, wanted) -> wanted.stream().map(one -> Optional.<IdeaProduct>empty()).toList();
    }
}
