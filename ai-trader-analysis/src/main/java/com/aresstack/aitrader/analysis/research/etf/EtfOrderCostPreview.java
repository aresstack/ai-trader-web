package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * Asks the broker's non-binding cost preview what the planned purchase would cost, so the
 * calculated purchase costs can be compared with it. The port only reads costs; nothing here can
 * place an order. A broker without cost preview answers "not available" and is never contacted.
 */
public final class EtfOrderCostPreview {
    /**
     * @param purchaseCosts transaction costs the broker named; empty when it named none or none could be asked
     * @param note          why there is no figure; empty when there is one
     * @param at            when the answer was received
     */
    public record Answer(Optional<Money> purchaseCosts, String note, Instant at) {
        public boolean available() {
            return purchaseCosts.isPresent();
        }
    }

    private final Supplier<OrderCostPort> port;
    private final Duration timeout;
    private final Clock clock;

    /** @param port asked for at every request, because the source may change with the connection */
    public EtfOrderCostPreview(Supplier<OrderCostPort> port, Duration timeout, Clock clock) {
        this.port = Objects.requireNonNull(port, "port");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /** A preview that is never available, e.g. without a broker connection. */
    public static EtfOrderCostPreview unavailable(String reason, Clock clock) {
        return new EtfOrderCostPreview(() -> OrderCostPort.unavailable(reason), Duration.ofSeconds(1), clock);
    }

    /** Costs of buying the quantity with a limit at the ask; blocks until the answer or the timeout. */
    public Answer purchase(Listing listing, BigDecimal quantity, BigDecimal ask) {
        if (quantity == null || quantity.signum() <= 0 || ask == null || ask.signum() <= 0) {
            return none("Ohne Stückzahl und Briefkurs gibt es keine Orderkostenvorschau.");
        }
        OrderCostPort source;
        OrderDraft draft;
        try {
            source = port.get();
            if (source == null) return none("Orderkostenvorschau nicht verfügbar.");
            draft = OrderDraft.builder(listing, OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, quantity).limit(ask).build();
            Optional<String> obstacle = source.incompatibility(draft);
            if (obstacle.isPresent()) return none("Orderkostenvorschau nicht verfügbar: " + obstacle.get());
        } catch (RuntimeException failure) {
            return none("Orderkostenvorschau nicht verfügbar: " + reason(failure));
        }
        CompletableFuture<CostEstimate> answer = new CompletableFuture<>();
        Subscription subscription = null;
        try {
            subscription = source.estimate(draft, answer::complete, answer::completeExceptionally);
            CostEstimate estimate = answer.get(timeout.toMillis(), TimeUnit.MILLISECONDS);
            Optional<CostEstimate.Money> costs = estimate.transactionCosts();
            if (costs.isEmpty()) return none("Die Orderkostenvorschau nennt keine eindeutigen Kaufkosten.");
            return new Answer(Optional.of(new Money(costs.get().amount(), costs.get().currency())), "", clock.instant());
        } catch (TimeoutException late) {
            return none("Orderkostenvorschau: keine Antwort innerhalb von " + timeout.toSeconds() + " s.");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return none("Orderkostenvorschau abgebrochen.");
        } catch (ExecutionException failed) {
            return none("Orderkostenvorschau fehlgeschlagen: " + reason(failed.getCause()));
        } catch (RuntimeException failure) {
            return none("Orderkostenvorschau fehlgeschlagen: " + reason(failure));
        } finally {
            if (subscription != null) {
                try {
                    subscription.close();
                } catch (RuntimeException ignored) {
                    // a failed unsubscribe must not hide the answer
                }
            }
        }
    }

    private Answer none(String note) {
        return new Answer(Optional.empty(), note, clock.instant());
    }

    private static String reason(Throwable failure) {
        return failure == null || failure.getMessage() == null || failure.getMessage().isBlank() ? "keine Angabe" : failure.getMessage();
    }
}
