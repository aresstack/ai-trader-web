package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The test adapter for the broker's non-binding cost information. It answers with the numbers of
 * the shared demo tariff (a sale from 1,000 EUR volume is free, a smaller one and every purchase
 * cost 3.90 EUR), priced at the limit or, without one, at the current demo bid or ask. In held
 * mode answers wait until {@link #release()}, so a test can let the account or the draft change
 * while a request is under way; a released answer is delivered even to a closed request, as a
 * late broker answer would be. No order function exists here.
 */
public final class DemoOrderCosts implements OrderCostPort {
    private record Pending(OrderDraft draft, Consumer<CostEstimate> onEstimate) {
    }

    private final Clock clock;
    private final Function<Listing, BigDecimal[]> bidAsk;
    private final List<Pending> pending = new ArrayList<>();
    private boolean held;
    private int requests;

    /** @param bidAsk current bid and ask of a listing, either may be {@code null} */
    public DemoOrderCosts(Clock clock, Function<Listing, BigDecimal[]> bidAsk) {
        this.clock = clock;
        this.bidAsk = bidAsk;
    }

    @Override public Optional<String> incompatibility(OrderDraft draft) {
        return price(draft) == null ? Optional.of("Ohne Limit und ohne Kurs lässt sich das Ordervolumen nicht bestimmen.") : Optional.empty();
    }

    @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
        synchronized (this) {
            requests++;
            if (held) {
                pending.add(new Pending(draft, onEstimate));
                return () -> { };
            }
        }
        onEstimate.accept(answer(draft));
        return () -> { };
    }

    /** Keep answers back until {@link #release()}. */
    public synchronized void hold() {
        held = true;
    }

    /** Deliver every answer that was kept back, in the order of the requests, and answer directly again. */
    public void release() {
        List<Pending> due;
        synchronized (this) {
            held = false;
            due = List.copyOf(pending);
            pending.clear();
        }
        for (Pending request : due) request.onEstimate().accept(answer(request.draft()));
    }

    public synchronized int requests() {
        return requests;
    }

    /** The demo tariff's answer for a draft. */
    public CostEstimate answer(OrderDraft draft) {
        BigDecimal price = price(draft);
        if (price == null) throw new IllegalStateException("Ohne Limit und ohne Kurs lässt sich das Ordervolumen nicht bestimmen.");
        BigDecimal volume = price.multiply(draft.quantity());
        BigDecimal fee = fee(draft.side(), volume);
        String basis = draft.limit() != null ? "Limit" : draft.side() == OrderDraft.Side.BUY ? "Demo-Briefkurs" : "Demo-Geldkurs";
        return new CostEstimate(draft, Optional.of(volume), "EUR", "EUR",
                Optional.of(new CostEstimate.PriceBasis(price, "EUR", basis)),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Demo-Orderentgelt (" + TradingFixtures.TARIFF_VERSION + ")", fee, "EUR")),
                clock.instant());
    }

    /** What the demo tariff takes for an order of this volume. */
    static BigDecimal fee(OrderDraft.Side side, BigDecimal volume) {
        boolean free = side == OrderDraft.Side.SELL && volume.compareTo(new BigDecimal(TradingFixtures.FEE_THRESHOLD)) >= 0;
        return free ? new BigDecimal("0.00") : new BigDecimal(TradingFixtures.SMALL_ORDER_FEE);
    }

    private BigDecimal price(OrderDraft draft) {
        if (draft.limit() != null) return draft.limit();
        BigDecimal[] quote = bidAsk.apply(draft.listing());
        if (quote == null) return null;
        return draft.side() == OrderDraft.Side.BUY ? quote[1] : quote[0];
    }
}
