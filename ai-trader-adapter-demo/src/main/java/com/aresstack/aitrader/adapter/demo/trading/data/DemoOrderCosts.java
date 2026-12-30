package com.aresstack.aitrader.adapter.demo.trading.data;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * The test adapter for the broker's non-binding cost information. It answers with the numbers of
 * the shared demo tariff (a sale from 1,000 EUR volume is free, a smaller one and every purchase
 * cost 3.90 EUR, every order at an exchange in America 12.90 EUR), priced at the limit or, without
 * one, at the current demo bid or ask. The value of an order is stated in the currency of its
 * exchange, the fee always in euros, as a German bank does. In held mode answers wait until
 * {@link #release()}, so a test can let the account or the draft change while a request is under
 * way; a released answer is delivered even to a closed request, as a late broker answer would be.
 * No order function exists here.
 */
public final class DemoOrderCosts implements OrderCostPort {
    private record Pending(OrderDraft draft, Consumer<CostEstimate> onEstimate) {
    }

    private static final Set<String> AMERICA = Set.of(TradingFixtures.AMERICAN_VENUES.split("\\|"));

    private final Clock clock;
    private final Function<Listing, BigDecimal[]> bidAsk;
    private final Function<String, BigDecimal> perEuro;
    private final List<Pending> pending = new ArrayList<>();
    private boolean held;
    private int requests;

    /** @param bidAsk current bid and ask of a listing, either may be {@code null} */
    public DemoOrderCosts(Clock clock, Function<Listing, BigDecimal[]> bidAsk) {
        this(clock, bidAsk, currency -> BigDecimal.ONE);
    }

    /** @param perEuro units of a currency for one euro; {@code null} while the rate is unknown */
    public DemoOrderCosts(Clock clock, Function<Listing, BigDecimal[]> bidAsk, Function<String, BigDecimal> perEuro) {
        this.clock = clock;
        this.bidAsk = bidAsk;
        this.perEuro = perEuro;
    }

    @Override public Optional<String> incompatibility(OrderDraft draft) {
        if (price(draft) == null) return Optional.of("Ohne Limit und ohne Kurs lässt sich das Ordervolumen nicht bestimmen.");
        return perEuro.apply(currency(draft)) == null ? Optional.of("Der Wechselkurs für diese Order ist gerade nicht bekannt.") : Optional.empty();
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
        incompatibility(draft).ifPresent(reason -> { throw new IllegalStateException(reason); });
        BigDecimal price = price(draft);
        String currency = currency(draft);
        BigDecimal volume = price.multiply(draft.quantity());
        BigDecimal fee = fee(draft, volume.divide(perEuro.apply(currency), MathContext.DECIMAL64));
        String basis = draft.limit() != null ? "Limit" : draft.side() == OrderDraft.Side.BUY ? "Demo-Briefkurs" : "Demo-Geldkurs";
        return new CostEstimate(draft, Optional.of(volume), currency, "EUR",
                Optional.of(new CostEstimate.PriceBasis(price, currency, basis)),
                List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Demo-Orderentgelt (" + TradingFixtures.TARIFF_VERSION + ")", fee, "EUR")),
                clock.instant());
    }

    /** What the demo tariff takes for an order, in euros. */
    static BigDecimal fee(OrderDraft draft, BigDecimal euros) {
        if (AMERICA.contains(draft.listing().exchangeId())) return new BigDecimal(TradingFixtures.AMERICAN_ORDER_FEE);
        boolean free = draft.side() == OrderDraft.Side.SELL && euros.compareTo(new BigDecimal(TradingFixtures.FEE_THRESHOLD)) >= 0;
        return free ? new BigDecimal("0.00") : new BigDecimal(TradingFixtures.SMALL_ORDER_FEE);
    }

    private static String currency(OrderDraft draft) {
        String currency = draft.listing().currency();
        return currency == null || currency.isBlank() ? "EUR" : currency;
    }

    private BigDecimal price(OrderDraft draft) {
        if (draft.limit() != null) return draft.limit();
        BigDecimal[] quote = bidAsk.apply(draft.listing());
        if (quote == null) return null;
        return draft.side() == OrderDraft.Side.BUY ? quote[1] : quote[0];
    }
}
