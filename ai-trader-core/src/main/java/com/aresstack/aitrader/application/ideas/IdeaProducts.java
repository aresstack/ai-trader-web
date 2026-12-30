package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.ideas.IdeaProduct;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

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

    /**
     * Looks for what one idea can be followed with at the prices of this moment, the best product of every kind.
     * Returns at once; {@code then} is called on another thread each time more is known, always with everything
     * found so far. Closing the subscription ends the search.
     *
     * @param chosen products the idea was made with; one of them stays as long as it is still traded and fits
     */
    default Subscription follow(Wanted wanted, List<IdeaProduct> chosen, Consumer<List<IdeaProduct>> then) {
        return () -> { };
    }

    static IdeaProducts none() {
        return (kind, wanted) -> wanted.stream().map(one -> Optional.<IdeaProduct>empty()).toList();
    }
}
