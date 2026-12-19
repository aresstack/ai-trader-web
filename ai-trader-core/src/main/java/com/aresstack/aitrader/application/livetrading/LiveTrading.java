package com.aresstack.aitrader.application.livetrading;

import com.aresstack.aitrader.application.port.QuoteAcceptancePort;
import com.aresstack.aitrader.application.port.QuoteRequestPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.livetrading.AcceptanceResult;
import com.aresstack.aitrader.domain.livetrading.BankApproval;
import com.aresstack.aitrader.domain.livetrading.BankChallenge;
import com.aresstack.aitrader.domain.livetrading.QuoteCapabilities;
import com.aresstack.aitrader.domain.livetrading.QuotePartner;
import com.aresstack.aitrader.domain.livetrading.QuoteRequest;
import com.aresstack.aitrader.domain.livetrading.QuoteResponse;
import com.aresstack.aitrader.domain.livetrading.QuoteState;
import com.aresstack.aitrader.domain.livetrading.QuoteStatus;
import com.aresstack.aitrader.domain.livetrading.TradeQuote;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.TimeUnit;

/**
 * LiveTrading: off-exchange quote requests with a strictly separated binding acceptance.
 *
 * <p>Requesting a quote is non-binding and only uses {@link QuoteRequestPort}. Accepting runs in
 * three explicit steps, each re-checking that the quote is still tradeable:
 * {@link #preview} shows exactly what would be traded, {@link #requestApproval} requires the
 * user's confirmation of that preview, and {@link #accept} requires the bank's approval of the
 * resulting challenge. Expired, rejected, changed or timed-out quotes are never tradeable; a new
 * request can be made instead.
 */
public final class LiveTrading {
    public static final Duration DEFAULT_RESPONSE_TIMEOUT = Duration.ofSeconds(20);

    private final QuoteRequestPort quotes;
    private final QuoteAcceptancePort acceptance;
    private final Clock clock;
    private final Duration responseTimeout;

    public LiveTrading(QuoteRequestPort quotes, QuoteAcceptancePort acceptance, Clock clock, Duration responseTimeout) {
        this.quotes = Objects.requireNonNull(quotes, "quotes");
        this.acceptance = Objects.requireNonNull(acceptance, "acceptance");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.responseTimeout = Objects.requireNonNull(responseTimeout, "responseTimeout");
        if (responseTimeout.isNegative() || responseTimeout.isZero()) {
            throw new IllegalArgumentException("Response timeout must be positive.");
        }
    }

    /** Without LiveTrading, e.g. for a broker whose quote interface is not verified. */
    public static LiveTrading unavailable() {
        return new LiveTrading(QuoteRequestPort.unavailable(), QuoteAcceptancePort.disabled(),
                Clock.systemUTC(), DEFAULT_RESPONSE_TIMEOUT);
    }

    public Instant now() {
        return clock.instant();
    }

    public QuoteCapabilities capabilities(Listing listing) {
        Objects.requireNonNull(listing, "listing");
        QuoteCapabilities result = quotes.capabilities(listing);
        return result == null ? QuoteCapabilities.none(listing) : result;
    }

    /** Whether a binding acceptance can be offered at all. */
    public boolean acceptanceAvailable() {
        return acceptance.available();
    }

    /**
     * Request a non-binding quote for the draft's listing, side and quantity. Invalid requests are
     * refused before anything is sent; the returned state never completes exceptionally.
     */
    public CompletableFuture<QuoteState> request(OrderDraft draft, QuotePartner partner, QuoteCapabilities capabilities) {
        Objects.requireNonNull(draft, "draft");
        Objects.requireNonNull(capabilities, "capabilities");
        if (!capabilities.listing().id().equals(draft.listing().id())) {
            throw new IllegalArgumentException("Handelsplatz der Preisanfrage passt nicht zum Orderentwurf.");
        }
        capabilities.violation(partner, draft.side(), draft.quantity()).ifPresent(reason -> {
            throw new IllegalArgumentException(reason);
        });
        QuoteRequest request = QuoteRequest.of(draft, partner, clock.instant());
        CompletableFuture<QuoteResponse> answer;
        try {
            answer = quotes.requestQuote(request);
        } catch (RuntimeException failure) {
            answer = CompletableFuture.failedFuture(failure);
        }
        if (answer == null) answer = CompletableFuture.failedFuture(new IllegalStateException("Keine Antwort."));
        QuoteState pending = QuoteState.pending(request);
        return answer.thenApply(response -> received(pending, response))
                .exceptionally(failure -> pending.with(QuoteStatus.FAILED, describe(failure)))
                .completeOnTimeout(pending.with(QuoteStatus.TIMED_OUT, "Keine Antwort innerhalb von "
                        + responseTimeout.toSeconds() + " s."), responseTimeout.toMillis(), TimeUnit.MILLISECONDS);
    }

    /** Map a broker answer, refusing late, already expired or mismatching quotes. */
    QuoteState received(QuoteState pending, QuoteResponse response) {
        Instant now = clock.instant();
        if (Duration.between(pending.request().requestedAt(), now).compareTo(responseTimeout) > 0) {
            return pending.with(QuoteStatus.TIMED_OUT, "Antwort kam nach Ablauf der Wartezeit.");
        }
        return switch (response) {
            case QuoteResponse.Rejected rejected -> pending.with(QuoteStatus.REJECTED, rejected.reason());
            case QuoteResponse.Offered offered -> offered(pending, offered.quote(), now);
            case null -> pending.with(QuoteStatus.FAILED, "Keine Antwort.");
        };
    }

    private static QuoteState offered(QuoteState pending, TradeQuote quote, Instant now) {
        QuoteRequest request = pending.request();
        if (!quote.partner().equals(request.partner())) {
            return pending.with(QuoteStatus.REJECTED, quote, "Quote stammt von einem anderen Handelspartner.");
        }
        if (quote.quantity().compareTo(request.quantity()) != 0) {
            return pending.with(QuoteStatus.REJECTED, quote, "Quote gilt für eine andere Menge.");
        }
        String currency = request.listing().currency();
        if (quote.currency().isBlank()) {
            return pending.with(QuoteStatus.REJECTED, quote, "Währung der Quote nicht bestätigt.");
        }
        if (!currency.isBlank() && !currency.equalsIgnoreCase(quote.currency())) {
            return pending.with(QuoteStatus.REJECTED, quote, "Quote in abweichender Währung " + quote.currency() + ".");
        }
        if (quote.validUntil() == null) {
            return pending.with(QuoteStatus.REJECTED, quote, "Gültigkeit der Quote nicht bestätigt.");
        }
        if (!quote.validAt(now)) return pending.with(QuoteStatus.EXPIRED, quote, "Quote bereits abgelaufen.");
        return pending.with(QuoteStatus.OFFERED, quote, "");
    }

    /** Re-evaluate a state at the current time: an offered quote past its validity has expired. */
    public QuoteState refresh(QuoteState state) {
        Objects.requireNonNull(state, "state");
        if (state.status() == QuoteStatus.OFFERED && !state.tradeableAt(clock.instant())) {
            return state.with(QuoteStatus.EXPIRED, "Quote abgelaufen.");
        }
        return state;
    }

    /** Ask again with the same partner, side and quantity. */
    public CompletableFuture<QuoteState> requestAgain(QuoteState previous, QuoteCapabilities capabilities) {
        Objects.requireNonNull(previous, "previous");
        if (!previous.canRequestAgain()) throw new IllegalStateException("Preisanfrage läuft noch oder ist abgeschlossen.");
        QuoteRequest request = previous.request();
        OrderDraft draft = new OrderDraft(request.listing(), request.side(), OrderDraft.Type.MARKET,
                request.quantity(), null, null, null);
        return request(draft, request.partner(), capabilities);
    }

    /**
     * Step 1 of a binding acceptance: describe exactly what would be traded. The draft is a limit
     * order at the quoted price so it can be reviewed with the regular order review.
     */
    public AcceptancePreview preview(QuoteState state) {
        TradeQuote quote = requireTradeable(state);
        QuoteRequest request = state.request();
        OrderDraft draft = new OrderDraft(request.listing(), request.side(), OrderDraft.Type.LIMIT,
                quote.quantity(), quote.price(), null, null);
        return new AcceptancePreview(UUID.randomUUID().toString(), state, draft, clock.instant());
    }

    /**
     * Step 2: after the user explicitly confirmed the preview, ask the bank for an approval
     * challenge. Refused when the confirmation does not belong to the preview or the quote is
     * no longer tradeable.
     */
    public BankChallenge requestApproval(AcceptancePreview preview, AcceptancePreview.Confirmation confirmation) {
        Objects.requireNonNull(preview, "preview");
        if (confirmation == null || !confirmation.previewId().equals(preview.id())) {
            throw new IllegalStateException("Die Vorschau wurde nicht ausdrücklich bestätigt.");
        }
        requireAcceptance();
        TradeQuote quote = requireTradeable(preview.state());
        BankChallenge challenge = acceptance.requestApproval(quote);
        if (challenge == null || !challenge.quoteId().equals(quote.quoteId())) {
            throw new IllegalStateException("Bankfreigabe passt nicht zur Quote.");
        }
        return challenge;
    }

    /** Step 3: accept with the bank's approval and map the answer to the new state. */
    public QuoteState accept(AcceptancePreview preview, BankChallenge challenge, BankApproval approval) {
        Objects.requireNonNull(preview, "preview");
        Objects.requireNonNull(challenge, "challenge");
        requireAcceptance();
        if (approval == null || !approval.challengeId().equals(challenge.id())) {
            throw new IllegalStateException("Bankfreigabe fehlt.");
        }
        QuoteState state = preview.state();
        TradeQuote quote = state.quote().orElseThrow();
        if (!challenge.quoteId().equals(quote.quoteId())) throw new IllegalStateException("Bankfreigabe passt nicht zur Quote.");
        if (!state.tradeableAt(clock.instant())) return refresh(state).with(QuoteStatus.EXPIRED, "Quote abgelaufen.");
        AcceptanceResult result;
        try {
            result = acceptance.accept(quote, challenge, approval);
        } catch (RuntimeException failure) {
            // The broker may have executed the trade even though the answer was lost.
            return state.with(QuoteStatus.FAILED, "Annahmestatus unbekannt. Orderbuch prüfen.");
        }
        return switch (result) {
            case AcceptanceResult.Accepted accepted -> state.with(QuoteStatus.ACCEPTED, "Angenommen, Order " + accepted.orderId() + ".");
            case AcceptanceResult.PriceChanged changed -> state.with(QuoteStatus.PRICE_CHANGED, changed.newQuote(),
                    "Preis geändert. Bitte neu anfragen.");
            case AcceptanceResult.Expired expired -> state.with(QuoteStatus.EXPIRED, "Quote abgelaufen.");
            case AcceptanceResult.Rejected rejected -> state.with(QuoteStatus.REJECTED, rejected.reason());
            case null -> state.with(QuoteStatus.FAILED, "Annahmestatus unbekannt. Orderbuch prüfen.");
        };
    }

    private void requireAcceptance() {
        if (!acceptance.available()) throw new IllegalStateException("Annahme von Quotes ist nicht freigeschaltet.");
    }

    private TradeQuote requireTradeable(QuoteState state) {
        Objects.requireNonNull(state, "state");
        if (!state.tradeableAt(clock.instant())) throw new IllegalStateException("Quote ist nicht handelbar.");
        return state.quote().orElseThrow();
    }

    private static String describe(Throwable failure) {
        Throwable cause = failure instanceof CompletionException && failure.getCause() != null ? failure.getCause() : failure;
        String message = cause.getMessage();
        return message == null || message.isBlank() ? "Preisanfrage fehlgeschlagen." : message;
    }
}
