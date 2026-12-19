package com.aresstack.aitrader.application.livetrading;

import com.aresstack.aitrader.application.port.QuoteAcceptancePort;
import com.aresstack.aitrader.application.port.QuoteRequestPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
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
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/** All quote answers are synthetic; nothing here reaches a broker. */
class LiveTradingTest {
    private static final Instant T0 = Instant.parse("2026-12-19T10:00:00Z");
    private final MutableClock clock = new MutableClock(T0);
    private final Listing listing = new Listing(new ListingId("SYN.LT"), "SYN", "LT", "LiveTrading", "EUR", BigDecimal.ONE);
    private final QuotePartner partner = new QuotePartner("MM1", "Synthetischer Market Maker");
    private final QuoteCapabilities capabilities = new QuoteCapabilities(listing, List.of(partner),
            Set.of(OrderDraft.Side.BUY, OrderDraft.Side.SELL), BigDecimal.ONE, new BigDecimal("1000"));
    private final RecordingAcceptance acceptance = new RecordingAcceptance();

    @Test void requestAloneNeverTradesAndShowsPriceCurrencyQuantityAndValidity() {
        LiveTrading trading = trading(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15)));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.OFFERED, state.status());
        TradeQuote quote = state.quote().orElseThrow();
        assertEquals(new BigDecimal("10.50"), quote.price());
        assertEquals("EUR", quote.currency());
        assertEquals(new BigDecimal("10"), quote.quantity());
        assertEquals(T0.plusSeconds(15), quote.validUntil());
        assertTrue(state.tradeableAt(clock.instant()));
        assertEquals(0, acceptance.calls.size(), "a quote request must never reach the acceptance port");
    }

    @Test void quoteExpiresAndCanBeRequestedAgain() {
        LiveTrading trading = trading(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15)));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        clock.advance(Duration.ofSeconds(15));
        QuoteState expired = trading.refresh(state);
        assertEquals(QuoteStatus.EXPIRED, expired.status());
        assertFalse(expired.tradeableAt(clock.instant()));
        assertThrows(IllegalStateException.class, () -> trading.preview(expired));
        assertTrue(expired.canRequestAgain());
        QuoteState again = trading.requestAgain(expired, capabilities).join();
        assertEquals(QuoteStatus.OFFERED, again.status());
        assertEquals(T0.plusSeconds(30), again.quote().orElseThrow().validUntil());
    }

    @Test void alreadyExpiredOrUnconfirmedQuotesAreNotTradeable() {
        QuoteState expired = trading(request -> offered("Q1", "10.50", "10", Duration.ZERO))
                .request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.EXPIRED, expired.status());
        QuoteState unconfirmed = trading(request -> CompletableFuture.completedFuture(new QuoteResponse.Offered(
                new TradeQuote("Q2", partner, new BigDecimal("10.5"), "EUR", new BigDecimal("10"), T0, null))))
                .request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.REJECTED, unconfirmed.status());
        assertFalse(unconfirmed.tradeableAt(T0));
        QuoteState otherQuantity = trading(request -> offered("Q3", "10.50", "5", Duration.ofSeconds(15)))
                .request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.REJECTED, otherQuantity.status());
    }

    @Test void quoteWithoutCurrencyIsNotTradeable() {
        QuoteState state = trading(request -> CompletableFuture.completedFuture(new QuoteResponse.Offered(
                new TradeQuote("Q1", partner, new BigDecimal("10.5"), null, BigDecimal.TEN, T0, T0.plusSeconds(15)))))
                .request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.REJECTED, state.status());
        assertFalse(state.tradeableAt(T0));
    }

    @Test void lostAcceptanceAnswerLeavesNoTradeableQuote() {
        LiveTrading trading = trading(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15)));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        AcceptancePreview preview = trading.preview(state);
        BankChallenge challenge = trading.requestApproval(preview, preview.confirm(clock.instant()));
        acceptance.failure = new IllegalStateException("Verbindung verloren");
        QuoteState unknown = trading.accept(preview, challenge, new BankApproval(challenge.id(), "123456"));
        assertEquals(QuoteStatus.FAILED, unknown.status());
        assertTrue(unknown.message().contains("Orderbuch"));
        assertFalse(unknown.tradeableAt(clock.instant()));
        assertThrows(IllegalStateException.class, () -> trading.preview(unknown));
    }

    @Test void rejectionIsShownAndRetryable() {
        QuoteState state = trading(request -> CompletableFuture.completedFuture(
                new QuoteResponse.Rejected("Kein Preis verfügbar"))).request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.REJECTED, state.status());
        assertEquals("Kein Preis verfügbar", state.message());
        assertTrue(state.quote().isEmpty());
        assertTrue(state.canRequestAgain());
    }

    @Test void timeoutWhenNoAnswerArrives() {
        LiveTrading trading = new LiveTrading(port(request -> new CompletableFuture<>()), acceptance, clock,
                Duration.ofMillis(50));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.TIMED_OUT, state.status());
        assertFalse(state.tradeableAt(clock.instant()));
        assertTrue(state.canRequestAgain());
    }

    @Test void lateAnswerCountsAsTimeout() {
        LiveTrading trading = trading(request -> {
            clock.advance(Duration.ofSeconds(25));
            return offered("Q1", "10.50", "10", Duration.ofSeconds(15));
        });
        assertEquals(QuoteStatus.TIMED_OUT, trading.request(draft("10"), partner, capabilities).join().status());
    }

    @Test void brokerFailureIsNotTradeable() {
        QuoteState state = trading(request -> CompletableFuture.failedFuture(new IllegalStateException("Verbindung getrennt")))
                .request(draft("10"), partner, capabilities).join();
        assertEquals(QuoteStatus.FAILED, state.status());
        assertEquals("Verbindung getrennt", state.message());
    }

    @Test void capabilitiesAreCheckedBeforeSending() {
        List<QuoteRequest> sent = new ArrayList<>();
        LiveTrading trading = trading(request -> {
            sent.add(request);
            return offered("Q1", "10.50", "10", Duration.ofSeconds(15));
        });
        assertThrows(IllegalArgumentException.class, () -> trading.request(draft("5000"), partner, capabilities));
        assertThrows(IllegalArgumentException.class, () -> trading.request(draft("10"),
                new QuotePartner("OTHER", "Unbekannt"), capabilities));
        assertThrows(IllegalArgumentException.class, () -> trading.request(draft("10"), partner,
                QuoteCapabilities.none(listing)));
        QuoteCapabilities buyOnly = new QuoteCapabilities(listing, List.of(partner), Set.of(OrderDraft.Side.BUY), null, null);
        assertThrows(IllegalArgumentException.class, () -> trading.request(new OrderDraft(listing, OrderDraft.Side.SELL,
                OrderDraft.Type.MARKET, BigDecimal.TEN, null, null, null), partner, buyOnly));
        assertTrue(sent.isEmpty());
    }

    @Test void acceptanceNeedsPreviewConfirmationAndBankApproval() {
        LiveTrading trading = trading(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15)));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        AcceptancePreview preview = trading.preview(state);
        assertEquals(OrderDraft.Type.LIMIT, preview.draft().type());
        assertEquals(new BigDecimal("10.50"), preview.draft().limit());
        assertEquals(0, acceptance.calls.size(), "a preview must not contact the broker");

        assertThrows(IllegalStateException.class, () -> trading.requestApproval(preview, null));
        AcceptancePreview other = trading.preview(state);
        assertThrows(IllegalStateException.class, () -> trading.requestApproval(preview, other.confirm(clock.instant())));
        assertEquals(0, acceptance.calls.size());

        BankChallenge challenge = trading.requestApproval(preview, preview.confirm(clock.instant()));
        assertEquals(List.of("challenge:Q1"), acceptance.calls);
        assertThrows(IllegalStateException.class, () -> trading.accept(preview, challenge, null));
        assertThrows(IllegalStateException.class, () -> trading.accept(preview, challenge, new BankApproval("other", "123456")));
        assertEquals(List.of("challenge:Q1"), acceptance.calls);

        acceptance.result = new AcceptanceResult.Accepted("SYN-ORDER-1");
        QuoteState accepted = trading.accept(preview, challenge, new BankApproval(challenge.id(), "123456"));
        assertEquals(QuoteStatus.ACCEPTED, accepted.status());
        assertFalse(accepted.canRequestAgain());
        assertEquals(List.of("challenge:Q1", "accept:Q1"), acceptance.calls);
    }

    @Test void priceChangeAtAcceptanceIsNotTradeable() {
        LiveTrading trading = trading(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15)));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        AcceptancePreview preview = trading.preview(state);
        BankChallenge challenge = trading.requestApproval(preview, preview.confirm(clock.instant()));
        acceptance.result = new AcceptanceResult.PriceChanged(new TradeQuote("Q1b", partner, new BigDecimal("10.70"),
                "EUR", new BigDecimal("10"), clock.instant(), clock.instant().plusSeconds(15)));
        QuoteState changed = trading.accept(preview, challenge, new BankApproval(challenge.id(), "123456"));
        assertEquals(QuoteStatus.PRICE_CHANGED, changed.status());
        assertEquals(new BigDecimal("10.70"), changed.quote().orElseThrow().price());
        assertFalse(changed.tradeableAt(clock.instant()), "a changed price must be requested again");
        assertThrows(IllegalStateException.class, () -> trading.preview(changed));
        assertTrue(changed.canRequestAgain());
    }

    @Test void expiryDuringApprovalSkipsTheBroker() {
        LiveTrading trading = trading(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15)));
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        AcceptancePreview preview = trading.preview(state);
        BankChallenge challenge = trading.requestApproval(preview, preview.confirm(clock.instant()));
        clock.advance(Duration.ofSeconds(20));
        QuoteState expired = trading.accept(preview, challenge, new BankApproval(challenge.id(), "123456"));
        assertEquals(QuoteStatus.EXPIRED, expired.status());
        assertEquals(List.of("challenge:Q1"), acceptance.calls);
        acceptance.result = new AcceptanceResult.Expired();
        clock.set(T0);
        assertEquals(QuoteStatus.EXPIRED, trading.accept(preview, challenge,
                new BankApproval(challenge.id(), "123456")).status());
    }

    @Test void disabledAcceptanceRefusesEveryBindingStep() {
        LiveTrading trading = new LiveTrading(port(request -> offered("Q1", "10.50", "10", Duration.ofSeconds(15))),
                QuoteAcceptancePort.disabled(), clock, Duration.ofSeconds(20));
        assertFalse(trading.acceptanceAvailable());
        QuoteState state = trading.request(draft("10"), partner, capabilities).join();
        AcceptancePreview preview = trading.preview(state);
        assertThrows(IllegalStateException.class, () -> trading.requestApproval(preview, preview.confirm(clock.instant())));
        assertFalse(LiveTrading.unavailable().capabilities(listing).available());
    }

    private LiveTrading trading(Function<QuoteRequest, CompletableFuture<QuoteResponse>> answers) {
        return new LiveTrading(port(answers), acceptance, clock, Duration.ofSeconds(20));
    }

    private QuoteRequestPort port(Function<QuoteRequest, CompletableFuture<QuoteResponse>> answers) {
        return new QuoteRequestPort() {
            @Override public QuoteCapabilities capabilities(Listing value) { return capabilities; }
            @Override public CompletableFuture<QuoteResponse> requestQuote(QuoteRequest request) { return answers.apply(request); }
        };
    }

    private CompletableFuture<QuoteResponse> offered(String id, String price, String quantity, Duration validity) {
        Instant now = clock.instant();
        return CompletableFuture.completedFuture(new QuoteResponse.Offered(new TradeQuote(id, partner,
                new BigDecimal(price), "EUR", new BigDecimal(quantity), now, now.plus(validity))));
    }

    private OrderDraft draft(String quantity) {
        return new OrderDraft(listing, OrderDraft.Side.BUY, OrderDraft.Type.MARKET, new BigDecimal(quantity), null, null, null);
    }

    private static final class RecordingAcceptance implements QuoteAcceptancePort {
        final List<String> calls = new ArrayList<>();
        AcceptanceResult result = new AcceptanceResult.Rejected("nicht erwartet");
        RuntimeException failure;

        @Override public boolean available() { return true; }
        @Override public BankChallenge requestApproval(TradeQuote quote) {
            calls.add("challenge:" + quote.quoteId());
            return new BankChallenge("C-" + quote.quoteId(), quote.quoteId(), "photoTAN", "Synthetische Freigabe");
        }
        @Override public AcceptanceResult accept(TradeQuote quote, BankChallenge challenge, BankApproval approval) {
            calls.add("accept:" + quote.quoteId());
            if (failure != null) throw failure;
            return result;
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;
        MutableClock(Instant start) { now = start; }
        void advance(Duration duration) { now = now.plus(duration); }
        void set(Instant value) { now = value; }
        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }
}
