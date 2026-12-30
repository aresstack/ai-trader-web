package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.util.Optional;

/** Finds a product that is really traded and fits an idea. Only reads; nothing in here buys. */
@FunctionalInterface
public interface IdeaProducts {
    /**
     * The best product of a kind for an idea about a share. Asks a source and may take a while.
     *
     * @return empty when nothing fits or nobody can be asked right now; the typical product is shown then
     */
    Optional<IdeaProduct> find(TraderProfile.Product kind, IdeaSecurity security, TypicalProducts.Need need);

    static IdeaProducts none() {
        return (kind, security, need) -> Optional.empty();
    }
}
