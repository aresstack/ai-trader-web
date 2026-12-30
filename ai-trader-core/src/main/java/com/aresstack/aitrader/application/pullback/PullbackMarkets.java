package com.aresstack.aitrader.application.pullback;

import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.domain.pullback.PullbackUniverse;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** Which stocks there are, what they belong to and what stands for their market. */
public interface PullbackMarkets {
    /**
     * @param code code of the index it was found in, the best known first; empty for the user's own stocks
     */
    record Member(String isin, String name, HomeMarket market, String code) {
        public Member {
            Objects.requireNonNull(isin, "isin");
            Objects.requireNonNull(market, "market");
            name = name == null || name.isBlank() ? isin : name;
            code = code == null ? "" : code;
        }
    }

    /** The index a market is measured by. */
    record Benchmark(String isin, String name, HomeMarket market) { }

    /** The stocks of a universe, each once; empty while they are not known. Blocking. */
    List<Member> members(PullbackUniverse universe);

    /** The groups the collector of daily prices keeps the stocks of a universe under, the most important first; empty for the user's own. */
    List<String> groups(PullbackUniverse universe);

    /** The sector of a stock; empty when none is known. */
    String sector(String isin);

    /** The home market of a stock, as far as one can tell without asking anybody. */
    HomeMarket market(String isin, String currency);

    Optional<Benchmark> benchmark(HomeMarket market);
}
