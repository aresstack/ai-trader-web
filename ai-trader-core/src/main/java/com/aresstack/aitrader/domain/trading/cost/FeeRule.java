package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * One validated price rule of a tariff. A criterion that is {@code null} or empty matches every
 * order; a fact that is not known stays {@code null} and is never read as zero.
 *
 * @param id               stable id within the tariff
 * @param broker           e.g. "comdirect"
 * @param depotModel       the broker's depot or price model; empty for all
 * @param venue            exchange id or LiveTrading partner the rule applies to; empty for all
 * @param issuer           issuer the rule is tied to (partner conditions); empty for all
 * @param productGroup     e.g. "WARRANT", "KNOCK_OUT", "CERTIFICATE", "SHARE", "ETF"; empty for all
 * @param side             buy or sell; {@code null} for both
 * @param orderType        order type; {@code null} for all
 * @param validFrom        first day the rule applies, in the tariff's time zone; {@code null} for open
 * @param validTo          last day the rule applies, inclusive; {@code null} for open
 * @param currency         currency of threshold and fees
 * @param minVolume        volume threshold the rule depends on; {@code null} when it has none
 * @param operator         how the order volume compares with {@code minVolume}
 * @param basis            what the percentage and the threshold refer to
 * @param feeSchedule      the broker's own fee
 * @param thirdPartyCosts  venue and other external costs per order; {@code null} when unknown
 * @param partialFills     how several executions of one order are charged
 * @param source           where the rule was read, e.g. a price list name and URL
 * @param checkedAt        when a person last checked the rule against the source; {@code null} when never
 */
public record FeeRule(String id, String broker, String depotModel, String venue, String issuer, String productGroup,
                      OrderDraft.Side side, OrderDraft.Type orderType, LocalDate validFrom, LocalDate validTo,
                      String currency, BigDecimal minVolume, VolumeOperator operator, Basis basis,
                      FeeSchedule feeSchedule, BigDecimal thirdPartyCosts, PartialFillPolicy partialFills,
                      String source, Instant checkedAt) {
    /** Amount the threshold and a percentage fee refer to. */
    public enum Basis {
        /** Quantity times execution or limit price. */
        ORDER_VOLUME,
        /** The fee does not depend on an amount. */
        NONE
    }

    /** How the broker charges an order that executes in several parts. */
    public enum PartialFillPolicy {
        /** One fee for the whole order, whatever the number of executions. */
        ONCE_PER_ORDER,
        /** One fee per trading day with executions. */
        ONCE_PER_DAY,
        /** Every execution is charged like an order of its own. */
        PER_EXECUTION,
        /** Not stated by the source; check the broker's cost information. */
        UNKNOWN
    }

    public FeeRule {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A fee rule needs an id.");
        broker = text(broker);
        depotModel = text(depotModel);
        venue = text(venue);
        issuer = text(issuer);
        productGroup = text(productGroup);
        if (currency == null || currency.isBlank()) throw new IllegalArgumentException("A fee rule needs a currency.");
        if (minVolume != null && operator == null) throw new IllegalArgumentException("A volume threshold needs an operator.");
        basis = basis == null ? Basis.ORDER_VOLUME : basis;
        Objects.requireNonNull(feeSchedule, "feeSchedule");
        partialFills = partialFills == null ? PartialFillPolicy.UNKNOWN : partialFills;
        source = text(source);
        if (validFrom != null && validTo != null && validFrom.isAfter(validTo)) {
            throw new IllegalArgumentException("validFrom must not be after validTo.");
        }
    }

    private static String text(String value) {
        return value == null ? "" : value.strip();
    }

    /** Whether the rule is in force on a day of the tariff's time zone; both boundary days count. */
    public boolean validOn(LocalDate day) {
        return (validFrom == null || !day.isBefore(validFrom)) && (validTo == null || !day.isAfter(validTo));
    }

    /** Whether the volume meets the rule's threshold; a rule without threshold accepts every volume. */
    public boolean volumeMatches(BigDecimal volume) {
        return minVolume == null || operator.satisfied(volume, minVolume);
    }
}
