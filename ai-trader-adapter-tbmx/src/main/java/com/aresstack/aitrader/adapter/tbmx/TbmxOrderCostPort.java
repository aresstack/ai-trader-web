package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.OrderDraft;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Set;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * The broker's own cost information for an order draft (service {@code costs}).
 *
 * <p>The inquiry is a read: it names the order form inside its parameters and creates nothing.
 * Request and answer follow the provider's web client (docs/analysis/2026-12-28-order-services-static.md);
 * the answer has not been compared with a live one yet, so every field is optional here and a
 * missing amount is left out instead of being shown as zero.
 */
public final class TbmxOrderCostPort implements OrderCostPort {
    private static final ObjectMapper JSON = new ObjectMapper().enable(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS);
    private final TbmxOrderChannel channel;
    private final Clock clock;

    public TbmxOrderCostPort(TbmxSnapshotClient client) {
        this(TbmxOrderChannel.of(client), Clock.systemUTC());
    }

    TbmxOrderCostPort(TbmxOrderChannel channel, Clock clock) {
        this.channel = channel;
        this.clock = clock;
    }

    @Override public Optional<String> incompatibility(OrderDraft draft) {
        return TbmxOrderTopics.unsupported(draft);
    }

    @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
        Optional<String> reason = incompatibility(draft);
        if (reason.isPresent()) throw new IllegalStateException(reason.get());
        AutoCloseable stream = channel.open(TbmxOrderTopics.costs(draft), payload -> {
            Optional<CostEstimate> estimate;
            try {
                estimate = decode(draft, payload);
            } catch (RuntimeException unreadable) {
                onError.accept(unreadable);
                return;
            }
            // An answer without cost entries is the service still calculating.
            estimate.ifPresent(onEstimate);
        }, onError);
        return () -> {
            try {
                stream.close();
            } catch (Exception ignored) {
                // Closing an ended stream is no failure of the inquiry.
            }
        };
    }

    /** Empty while the answer carries no cost entry yet. */
    Optional<CostEstimate> decode(OrderDraft draft, String payload) {
        JsonNode root;
        try {
            root = JSON.readTree(payload);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Die Kostenauskunft konnte nicht gelesen werden.");
        }
        JsonNode list = root == null ? null : root.path("costs");
        if (list == null || !list.isArray() || list.isEmpty()) return Optional.empty();
        JsonNode cost = list.get(0);
        if (!cost.isObject()) throw new IllegalStateException("Unbekanntes Format der Kostenauskunft.");
        boolean buy = draft.side() == OrderDraft.Side.BUY;
        List<CostEstimate.Item> items = new ArrayList<>();
        Set<CostEstimate.Phase> incomplete = EnumSet.noneOf(CostEstimate.Phase.class);
        add(items, incomplete, CostEstimate.Phase.TRANSACTION, cost.path(buy ? "buyCosts" : "sellCosts"));
        add(items, incomplete, CostEstimate.Phase.HOLDING, cost.path("holdCosts"));
        if (buy) add(items, incomplete, CostEstimate.Phase.EXIT, cost.path("sellCosts"));
        JsonNode value = cost.path("totalTradeValue");
        JsonNode price = cost.path("tradePrice");
        String tradeCurrency = text(value.path("currencyId"), text(cost.path("currencyId"), ""));
        Optional<CostEstimate.PriceBasis> basis = number(price.path("value")).map(amount ->
                new CostEstimate.PriceBasis(amount, text(price.path("currencyId"), tradeCurrency), "Kurs der Kostenauskunft"));
        return Optional.of(new CostEstimate(draft, number(value.path("value")), tradeCurrency,
                text(cost.path("invoiceCurrencyId"), ""), basis, items, clock.instant(), incomplete));
    }

    /** One group of the answer: its entries with the amount in the settlement currency, else as stated. */
    private static void add(List<CostEstimate.Item> items, Set<CostEstimate.Phase> incomplete, CostEstimate.Phase phase,
                            JsonNode group) {
        for (JsonNode element : group.path("elements")) {
            JsonNode amount = element.path("balance").path("value").isNumber() ? element.path("balance") : element.path("value");
            Optional<BigDecimal> stated = number(amount.path("value"));
            if (stated.isEmpty()) {
                // Never counted as zero: the phase is marked so that no sum is shown for it.
                incomplete.add(phase);
                continue;
            }
            String description = text(element.path("description"), text(element.path("elementType"), ""));
            items.add(new CostEstimate.Item(phase, description, stated.get(), text(amount.path("currencyId"), "")));
        }
    }

    private static Optional<BigDecimal> number(JsonNode node) {
        return node.isNumber() ? Optional.of(node.decimalValue()) : Optional.empty();
    }

    private static String text(JsonNode node, String otherwise) {
        return node.isTextual() && !node.textValue().isBlank() ? node.textValue() : otherwise;
    }
}
