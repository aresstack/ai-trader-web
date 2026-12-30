package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.domain.ideas.Horizon;
import com.aresstack.aitrader.domain.trader.TraderProfile;

import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * What the user wants proposals for, taken from the settings of the whole program.
 *
 * @param markets     codes of the markets to look at, e.g. {@code sp500}, {@code dax}
 * @param ownLists    whether the watchlists are looked at as well
 * @param horizons    how long an idea may be held; never empty
 * @param product     what the user buys most of the time: it stands beside every idea
 * @param falling     whether ideas for falling prices are wanted too
 */
public record IdeaPreferences(List<String> markets, boolean ownLists, Set<Horizon> horizons, TraderProfile.Product product,
                              boolean falling) {
    public IdeaPreferences {
        markets = markets == null ? List.of() : List.copyOf(new LinkedHashSet<>(markets));
        product = product == null ? TraderProfile.standard().preferred() : product;
        horizons = Collections.unmodifiableSet(horizons == null || horizons.isEmpty() ? EnumSet.allOf(Horizon.class) : EnumSet.copyOf(horizons));
    }

    /** Rising prices, any holding time, the product of the standard profile. */
    public static IdeaPreferences of(List<String> markets) {
        return new IdeaPreferences(markets, true, EnumSet.allOf(Horizon.class), null, false);
    }
}
