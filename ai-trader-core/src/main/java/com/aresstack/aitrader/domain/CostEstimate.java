package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Broker-supplied, non-binding cost preview for one order draft.
 *
 * <p>All amounts are taken from the provider as delivered; nothing is derived from fee rules.
 * The only local arithmetic is {@link #totalAmount()}, which combines the provider's trade value
 * with the provider's transaction costs when both are stated in the same currency.
 */
public record CostEstimate(OrderDraft draft, Optional<BigDecimal> tradeValue, String tradeCurrency,
                           String settlementCurrency, Optional<PriceBasis> priceBasis, List<Item> items,
                           Instant receivedAt, Set<Phase> incomplete) {

    /** An estimate whose listed items are all the provider named. */
    public CostEstimate(OrderDraft draft, Optional<BigDecimal> tradeValue, String tradeCurrency,
                        String settlementCurrency, Optional<PriceBasis> priceBasis, List<Item> items, Instant receivedAt) {
        this(draft, tradeValue, tradeCurrency, settlementCurrency, priceBasis, items, receivedAt, Set.of());
    }

    /** When a cost item applies, relative to the estimated order. */
    public enum Phase {
        /** Costs of executing this order. */
        TRANSACTION,
        /** Running costs while the position is held, usually per year. */
        HOLDING,
        /** Costs of a later closing order, shown for information only. */
        EXIT
    }

    /** Price the provider used for the trade value, e.g. the limit or the current ask. */
    public record PriceBasis(BigDecimal price, String currency, String description) {
        public PriceBasis {
            Objects.requireNonNull(price, "price");
            currency = currency == null ? "" : currency;
            description = description == null ? "" : description;
        }
    }

    /** One cost component as named by the provider. */
    public record Item(Phase phase, String description, BigDecimal amount, String currency) {
        public Item {
            Objects.requireNonNull(phase, "phase");
            Objects.requireNonNull(amount, "amount");
            description = description == null ? "" : description;
            currency = currency == null ? "" : currency;
        }
    }

    public CostEstimate {
        Objects.requireNonNull(draft, "draft");
        tradeValue = tradeValue == null ? Optional.empty() : tradeValue;
        tradeCurrency = tradeCurrency == null ? "" : tradeCurrency;
        settlementCurrency = settlementCurrency == null ? "" : settlementCurrency;
        priceBasis = priceBasis == null ? Optional.empty() : priceBasis;
        items = items == null ? List.of() : List.copyOf(items);
        Objects.requireNonNull(receivedAt, "receivedAt");
        incomplete = incomplete == null ? Set.of() : Set.copyOf(incomplete);
    }

    /** True when the provider named a component of this phase without an amount; its sum is then unknown. */
    public boolean incomplete(Phase phase) {
        return incomplete.contains(phase);
    }

    public List<Item> items(Phase phase) {
        return items.stream().filter(item -> item.phase() == phase).toList();
    }

    /**
     * Sum of the transaction costs; empty when the provider listed none, left a component without an
     * amount, omitted a currency or used several currencies.
     */
    public Optional<Money> transactionCosts() {
        List<Item> transaction = items(Phase.TRANSACTION);
        if (transaction.isEmpty() || incomplete(Phase.TRANSACTION)) return Optional.empty();
        String currency = transaction.get(0).currency();
        if (currency.isBlank()) return Optional.empty();
        if (transaction.stream().anyMatch(item -> !item.currency().equalsIgnoreCase(currency))) return Optional.empty();
        BigDecimal sum = transaction.stream().map(Item::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
        return Optional.of(new Money(sum, currency));
    }

    /**
     * Trade value plus transaction costs for a buy, minus them for a sell. Empty when either part is
     * missing, a currency is unknown or the currencies differ, because foreign currencies are never converted locally.
     */
    public Optional<Money> totalAmount() {
        if (tradeValue.isEmpty()) return Optional.empty();
        Optional<Money> costs = transactionCosts();
        if (tradeCurrency.isBlank() || costs.isEmpty() || !costs.get().currency().equalsIgnoreCase(tradeCurrency)) return Optional.empty();
        BigDecimal amount = draft.side() == OrderDraft.Side.BUY
                ? tradeValue.get().add(costs.get().amount())
                : tradeValue.get().subtract(costs.get().amount());
        return Optional.of(new Money(amount, tradeCurrency));
    }

    /** Amount with its currency code. */
    public record Money(BigDecimal amount, String currency) {
        public Money {
            Objects.requireNonNull(amount, "amount");
            currency = currency == null ? "" : currency;
        }
    }
}
