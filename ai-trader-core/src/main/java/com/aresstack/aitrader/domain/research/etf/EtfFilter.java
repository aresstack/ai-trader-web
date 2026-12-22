package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;

/**
 * What a profile demands of a share class beyond the index. A criterion that is {@code null}
 * accepts everything. A product whose value for a demanded criterion is unknown is neither
 * accepted nor rejected: it is listed as unverified.
 *
 * @param ucits             demanded UCITS status
 * @param distribution      demanded use of income
 * @param hedging           demanded currency hedging
 * @param hedgeCurrency     demanded hedge currency when {@code hedging} is HEDGED; empty for any
 * @param replication       demanded replication method
 * @param minFundVolume     smallest fund volume; compared only in the same currency
 * @param maxOngoingCharges highest ongoing charges in percent per year
 * @param minAverageVolume  smallest average daily turnover in shares at the source's market
 */
public record EtfFilter(EtfProduct.Ucits ucits, EtfProduct.Distribution distribution, EtfProduct.Hedging hedging,
                        String hedgeCurrency, EtfProduct.Replication replication, Money minFundVolume,
                        BigDecimal maxOngoingCharges, BigDecimal minAverageVolume) {
    public EtfFilter {
        ucits = ucits == EtfProduct.Ucits.UNKNOWN ? null : ucits;
        distribution = distribution == EtfProduct.Distribution.UNKNOWN ? null : distribution;
        hedging = hedging == EtfProduct.Hedging.UNKNOWN ? null : hedging;
        replication = replication == EtfProduct.Replication.UNKNOWN ? null : replication;
        hedgeCurrency = hedgeCurrency == null ? "" : hedgeCurrency.strip().toUpperCase(java.util.Locale.ROOT);
    }

    /** No demand at all. */
    public static EtfFilter any() {
        return new EtfFilter(null, null, null, "", null, null, null, null);
    }

    public EtfFilter withUcits(EtfProduct.Ucits value) {
        return new EtfFilter(value, distribution, hedging, hedgeCurrency, replication, minFundVolume, maxOngoingCharges, minAverageVolume);
    }

    public EtfFilter withDistribution(EtfProduct.Distribution value) {
        return new EtfFilter(ucits, value, hedging, hedgeCurrency, replication, minFundVolume, maxOngoingCharges, minAverageVolume);
    }

    public EtfFilter withHedging(EtfProduct.Hedging value, String currency) {
        return new EtfFilter(ucits, distribution, value, currency, replication, minFundVolume, maxOngoingCharges, minAverageVolume);
    }

    public EtfFilter withReplication(EtfProduct.Replication value) {
        return new EtfFilter(ucits, distribution, hedging, hedgeCurrency, value, minFundVolume, maxOngoingCharges, minAverageVolume);
    }

    public EtfFilter withMaxOngoingCharges(BigDecimal value) {
        return new EtfFilter(ucits, distribution, hedging, hedgeCurrency, replication, minFundVolume, value, minAverageVolume);
    }

    public EtfFilter withMinFundVolume(Money value) {
        return new EtfFilter(ucits, distribution, hedging, hedgeCurrency, replication, value, maxOngoingCharges, minAverageVolume);
    }

    public EtfFilter withMinAverageVolume(BigDecimal value) {
        return new EtfFilter(ucits, distribution, hedging, hedgeCurrency, replication, minFundVolume, maxOngoingCharges, value);
    }
}
