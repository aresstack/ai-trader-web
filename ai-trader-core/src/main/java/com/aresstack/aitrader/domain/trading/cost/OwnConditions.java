package com.aresstack.aitrader.domain.trading.cost;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Predicate;

/**
 * What the user pays differently from the broker's price list. It touches the broker's own fee only: neither what an
 * exchange charges, nor an order the list makes free anyway. Knock-outs stay at the list's price, because German law
 * forbids banks to reduce their fees since June 2026, whether by a discount or by an offer for new customers.
 *
 * @param discount  percent off the broker's fee, e.g. for many trades; {@code null} for none
 * @param flat      one amount for every order instead of the list's fee, e.g. for new customers; {@code null} for none
 * @param flatUntil last day of that amount, inclusive; {@code null} for open
 */
public record OwnConditions(BigDecimal discount, BigDecimal flat, LocalDate flatUntil) {
    public static final OwnConditions NONE = new OwnConditions(null, null, null);
    /** What the conditions count for: every product group but the knock-outs. */
    private static final String GROUPS = "SHARE|ETF|WARRANT|CERTIFICATE";

    public OwnConditions {
        if (discount != null && discount.signum() == 0) discount = null;
        if (discount != null && (discount.signum() < 0 || discount.compareTo(BigDecimal.valueOf(100)) > 0)) {
            throw new IllegalArgumentException("A discount lies between 0 and 100 percent.");
        }
        if (flat != null && flat.signum() < 0) throw new IllegalArgumentException("A fee is never negative.");
        if (flat == null) flatUntil = null;
    }

    public boolean none() {
        return discount == null && flat == null;
    }

    /**
     * The tariff with these conditions in it. A rule for every product stays for the knock-outs; the ones added beside it
     * name the other products and therefore count first.
     *
     * @param flatFor the rules the one amount stands in for; a price for new customers does not count abroad
     */
    public FeeTariff on(FeeTariff tariff, Predicate<FeeRule> flatFor) {
        Objects.requireNonNull(flatFor, "flatFor");
        if (none()) return tariff;
        List<FeeRule> rules = new ArrayList<>(tariff.rules());
        for (FeeRule rule : tariff.rules()) {
            if (!rule.productGroup().isEmpty() || free(rule.feeSchedule())) continue;
            boolean offered = flat != null && flatFor.test(rule);
            if (offered) rules.addAll(during(rule, "-fest", new FeeSchedule(flat, null, null, null), rule.validFrom(), flatUntil));
            if (discount == null || offered && flatUntil == null) continue;
            LocalDate from = offered ? later(rule.validFrom(), flatUntil.plusDays(1)) : rule.validFrom();
            rules.addAll(during(rule, "-rabatt", reduced(rule.feeSchedule()), from, null));
        }
        return new FeeTariff(tariff.version(), tariff.zone(), rules, tariff.source(), tariff.verified());
    }

    /** The rule for these days with another fee; empty when it does not count on any of them. */
    private static List<FeeRule> during(FeeRule rule, String ending, FeeSchedule schedule, LocalDate from, LocalDate to) {
        LocalDate last = to == null || rule.validTo() != null && rule.validTo().isBefore(to) ? rule.validTo() : to;
        if (from != null && last != null && from.isAfter(last)) return List.of();
        return List.of(new FeeRule(rule.id() + ending, rule.broker(), rule.depotModel(), rule.venue(), rule.issuer(), GROUPS, rule.side(), rule.orderType(),
                from, last, rule.currency(), rule.minVolume(), rule.operator(), rule.basis(), schedule, rule.thirdPartyCosts(), rule.partialFills(),
                rule.source(), rule.checkedAt()));
    }

    private static LocalDate later(LocalDate one, LocalDate other) {
        return one == null || one.isBefore(other) ? other : one;
    }

    private static boolean free(FeeSchedule schedule) {
        return schedule.percent() == null && schedule.minimum() == null && schedule.fixed() != null && schedule.fixed().signum() == 0;
    }

    /** The percentage comes off the result, so off every part that can make it up. */
    private FeeSchedule reduced(FeeSchedule schedule) {
        return new FeeSchedule(reduced(schedule.fixed()), reduced(schedule.percent()), reduced(schedule.minimum()), reduced(schedule.maximum()));
    }

    private BigDecimal reduced(BigDecimal amount) {
        return amount == null ? null : amount.multiply(BigDecimal.valueOf(100).subtract(discount)).movePointLeft(2);
    }
}
