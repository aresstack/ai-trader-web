package com.aresstack.aitrader.application.ideas;

import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.ideas.IdeaSecurity;

import java.util.List;
import java.util.Optional;

/** The securities a run goes through and their stored daily prices. Reading never asks a source twice for the same day. */
public interface IdeaMarkets {
    /**
     * A market the user can choose.
     *
     * @param homeMarket id of the market its members are at home in, e.g. {@code us}
     */
    record Market(String code, String label, String homeMarket) {
    }

    /** @param homeVolume whether the volume is that of the home market */
    record Bars(List<DailyBar> days, boolean homeVolume) {
        public Bars {
            days = List.copyOf(days);
        }
    }

    /** What can be chosen in the settings, best known first. */
    List<Market> choices();

    /** Every security of the chosen markets and, when wanted, of the user's own lists, each once. */
    List<IdeaSecurity> securities(IdeaPreferences preferences);

    /** The daily bars, oldest first; empty when none are known. May read from disk. */
    Optional<Bars> bars(IdeaSecurity security);

    /** Daily bars of the index that stands for a home market, for comparison; empty when none are known. */
    List<DailyBar> index(String homeMarket);

    /** What the user calls that index, e.g. "S&P 500"; empty without one. */
    default String indexName(String homeMarket) {
        return "";
    }
}
