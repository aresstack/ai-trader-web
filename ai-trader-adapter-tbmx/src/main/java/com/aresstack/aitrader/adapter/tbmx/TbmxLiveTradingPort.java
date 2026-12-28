package com.aresstack.aitrader.adapter.tbmx;

import com.aresstack.aitrader.application.port.QuoteAcceptancePort;
import com.aresstack.aitrader.application.port.QuoteRequestPort;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.AcceptanceResult;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.BankChallenge;
import com.aresstack.aitrader.domain.livetrading.QuoteCapabilities;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteResponse;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

/**
 * LiveTrading at the broker: price request to the partner of an off-exchange venue (service
 * {@code createQuoteRequest}) and trading at the offered price ({@code acceptQuoteRequest}).
 *
 * <p><b>Locked</b> like the order services: a price request already creates a request in the
 * customer's name, so the connection refuses both services until they are released. While locked
 * no venue is offered for LiveTrading. Behind the lock the handling follows the provider's web
 * client and is exercised with invented answers only.
 *
 * <p>The provider's client names no partner and asks for no further approval: the venue is the
 * partner and the signed-in session carries the trade.
 */
public final class TbmxLiveTradingPort implements QuoteRequestPort, QuoteAcceptancePort {
    private static final ObjectMapper JSON = new ObjectMapper();
    private final TbmxOrderChannel channel;
    private final Supplier<AccountId> account;
    private final Clock clock;
    private final Executor worker;
    private final Duration answerTimeout;
    private final boolean locked;

    public TbmxLiveTradingPort(TbmxSnapshotClient client, Supplier<AccountId> account, Executor worker) {
        this(TbmxOrderChannel.of(client), account, Clock.systemUTC(), worker, Duration.ofSeconds(60),
                TbmxReadOnlyGuard.locked("createQuoteRequest"));
    }

    TbmxLiveTradingPort(TbmxOrderChannel channel, Supplier<AccountId> account, Clock clock, Executor worker,
                        Duration answerTimeout, boolean locked) {
        this.channel = channel;
        this.account = account;
        this.clock = clock;
        this.worker = worker;
        this.answerTimeout = answerTimeout;
        this.locked = locked;
    }

    @Override public QuoteCapabilities capabilities(Listing listing) {
        if (locked) return QuoteCapabilities.none(listing);
        try {
            for (JsonNode venue : JSON.readTree(channel.snapshot(TbmxOrderTopics.tradeExchanges()))) {
                if (listing.exchangeId().equals(venue.path("id").asText(null))
                        && venue.path("createCaps").path("quoteRequest").asBoolean(false)) {
                    return new QuoteCapabilities(listing, List.of(new QuotePartner(listing.exchangeId(), listing.venue())),
                            Set.of(OrderDraft.Side.BUY, OrderDraft.Side.SELL), null, null);
                }
            }
        } catch (Exception unreadable) {
            // Without the venue list nothing can be said about this venue.
        }
        return QuoteCapabilities.none(listing);
    }

    @Override public CompletableFuture<QuoteResponse> requestQuote(QuoteRequest request) {
        AccountId depot = account.get();
        if (depot == null) return CompletableFuture.failedFuture(new IllegalStateException("Kein Depot ausgewählt."));
        return CompletableFuture.supplyAsync(() -> {
            TbmxOrderAction answer = send(TbmxOrderTopics.quoteRequest(depot, request.listing(), request.side(), request.quantity()));
            if (answer.status() == TbmxOrderAction.Status.FAILED) return new QuoteResponse.Rejected(answer.messages());
            TbmxOrderAction.Quote quote = answer.quote();
            BigDecimal price = quote == null ? null : request.side() == OrderDraft.Side.BUY ? quote.ask() : quote.bid();
            if (answer.status() != TbmxOrderAction.Status.SUCCEEDED || answer.orderId() == null || price == null || price.signum() <= 0) {
                return new QuoteResponse.Rejected(answer.messages().isBlank() ? "Kein Preis erhalten." : answer.messages());
            }
            return new QuoteResponse.Offered(new TradeQuote(answer.orderId(), request.partner(), price,
                    request.listing().currency(), request.quantity(), clock.instant(), quote.validUntil()));
        }, worker);
    }

    @Override public boolean available() {
        return !locked;
    }

    @Override public BankChallenge requestApproval(TradeQuote quote) {
        return new BankChallenge(quote.quoteId(), quote.quoteId(), "Sitzung", "Die angemeldete Sitzung genügt.");
    }

    @Override public AcceptanceResult accept(TradeQuote quote, BankChallenge challenge, BankApproval approval) {
        TbmxOrderAction answer = send(TbmxOrderTopics.acceptQuote(quote.quoteId()));
        if (answer.status() == TbmxOrderAction.Status.SUCCEEDED) {
            return new AcceptanceResult.Accepted(answer.orderId() == null ? quote.quoteId() : answer.orderId());
        }
        if (answer.status() == TbmxOrderAction.Status.FAILED) return new AcceptanceResult.Rejected(answer.messages());
        // Anything else leaves open whether the trade happened; the caller reports it as failed with unknown outcome.
        throw new IllegalStateException("Stand der Annahme unklar" + (answer.messages().isBlank() ? "." : ": " + answer.messages()));
    }

    private TbmxOrderAction send(String topic) {
        try {
            return TbmxOrderAction.await(channel, topic, answerTimeout.toMillis());
        } catch (TimeoutException open) {
            throw new IllegalStateException("Keine abschließende Antwort des Brokers (" + open.getMessage() + ").");
        }
    }
}
