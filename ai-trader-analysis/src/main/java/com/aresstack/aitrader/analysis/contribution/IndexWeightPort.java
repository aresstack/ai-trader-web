package com.aresstack.aitrader.analysis.contribution;

import java.util.List;
import java.util.Optional;

/**
 * Weights of the members of an index. Each weighting method (free-float capitalisation, price,
 * equal, published figures of a provider) is one implementation. Blocking.
 */
public interface IndexWeightPort {
    /**
     * @param members the aligned price series, for methods that derive weights from prices
     * @return empty when no reliable weights exist; the view then shows percentages only
     */
    Optional<IndexWeights> weights(String indexIsin, List<MemberSeries> members);

    static IndexWeightPort none() {
        return (indexIsin, members) -> Optional.empty();
    }
}
