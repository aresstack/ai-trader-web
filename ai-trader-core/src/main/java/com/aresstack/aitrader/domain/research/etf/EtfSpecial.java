package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * A broker's price promotion for selected ETFs, exactly as its terms state it. A promotion for
 * purchases says nothing about sales, and one for savings plans says nothing about a single order.
 *
 * @param isins               share classes that take part; participation is per product
 * @param venues              venues the promotion is tied to, as exchange ids or venue names; empty for all
 * @param sides               order sides the promotion covers
 * @param execution           whether it covers single orders or savings-plan executions
 * @param minVolume           order volume the promotion starts at; {@code null} when it has no threshold
 * @param operator            how the order volume compares with {@code minVolume}
 * @param validFrom           first day, in the tariff's time zone; {@code null} for open
 * @param validTo             last day, inclusive; {@code null} for open
 * @param eligibleDepotModels depot models that take part; empty means every model not excluded
 * @param excludedDepotModels depot models the terms exclude
 * @param fee                 the broker's fee under the promotion
 * @param thirdPartyCosts     venue and other external costs per order under the promotion; {@code null} when the terms do not state them
 * @param source              where the terms were read
 * @param checkedAt           when a person checked participation and terms; {@code null} when never
 */
public record EtfSpecial(String id, String label, Set<String> isins, Set<String> venues, Set<OrderDraft.Side> sides,
                         Execution execution, BigDecimal minVolume, VolumeOperator operator, String currency,
                         LocalDate validFrom, LocalDate validTo, Set<String> eligibleDepotModels,
                         Set<String> excludedDepotModels, FeeSchedule fee, BigDecimal thirdPartyCosts, String source,
                         Instant checkedAt) {
    public enum Execution {
        SINGLE_ORDER("Einmalorder"), SAVINGS_PLAN("Sparplan");

        private final String label;

        Execution(String label) { this.label = label; }

        public String label() { return label; }
    }

    public EtfSpecial {
        if (id == null || id.isBlank()) throw new IllegalArgumentException("A promotion needs an id.");
        label = label == null || label.isBlank() ? id : label.strip();
        isins = keys(isins);
        venues = keys(venues);
        sides = sides == null || sides.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(sides));
        execution = execution == null ? Execution.SINGLE_ORDER : execution;
        if (minVolume != null && operator == null) operator = VolumeOperator.GTE;
        currency = currency == null || currency.isBlank() ? "EUR" : currency.strip().toUpperCase(Locale.ROOT);
        eligibleDepotModels = keys(eligibleDepotModels);
        excludedDepotModels = keys(excludedDepotModels);
        java.util.Objects.requireNonNull(fee, "fee");
        source = source == null ? "" : source.strip();
        if (validFrom != null && validTo != null && validFrom.isAfter(validTo)) {
            throw new IllegalArgumentException("validFrom must not be after validTo.");
        }
    }

    private static Set<String> keys(Set<String> values) {
        if (values == null) return Set.of();
        return values.stream().filter(value -> value != null && !value.isBlank())
                .map(value -> value.strip().toUpperCase(Locale.ROOT)).collect(Collectors.toUnmodifiableSet());
    }

    public boolean includes(String isin) {
        return isin != null && isins.contains(isin.strip().toUpperCase(Locale.ROOT));
    }

    public boolean validOn(LocalDate day) {
        return (validFrom == null || !day.isBefore(validFrom)) && (validTo == null || !day.isAfter(validTo));
    }
}
