package com.aresstack.aitrader.domain.trading.derivative;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Set;

/**
 * What a product has to achieve for one plan; stored with the plan version so a comparison can
 * be repeated.
 *
 * @param targetUnderlying   price target of the underlying
 * @param targetDays         calendar days until the target is expected
 * @param minNetProfit       smallest net profit worth the trade at the target
 * @param riskBudget         capital the plan may put at stake
 * @param maxStressLoss      loss allowed in the worst scenario; {@code null} for the whole budget
 * @param timeBufferDays     days the product must run beyond the target day
 * @param feeProfile         tariff version the costs are calculated with
 * @param allowed            product kinds to consider
 */
public record ValuationProfile(BigDecimal targetUnderlying, int targetDays, Money minNetProfit, Money riskBudget,
                               Money maxStressLoss, int timeBufferDays, String feeProfile, Set<ProductType> allowed) {
    /** Remaining-term groups in calendar days that real products are sorted into. */
    public static final int[] MATURITY_BUCKETS = {30, 90, 180, 365, 540, 730};

    public ValuationProfile {
        feeProfile = feeProfile == null ? "" : feeProfile;
        allowed = allowed == null || allowed.isEmpty() ? Set.of(ProductType.DISCOUNT_CALL, ProductType.CLASSIC_CALL) : Set.copyOf(allowed);
    }

    /** The bucket whose term is closest to a number of remaining days. */
    public static int bucketFor(long days) {
        int best = MATURITY_BUCKETS[0];
        for (int bucket : MATURITY_BUCKETS) {
            if (Math.abs(bucket - days) < Math.abs(best - days)) best = bucket;
        }
        return best;
    }
}
