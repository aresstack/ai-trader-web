package com.aresstack.aitrader.application;

import com.aresstack.aitrader.domain.AccountCash;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderCapabilities;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Review an order draft locally against the latest quote and available cash.
 *
 * <p>The review never contacts the broker. The estimated value excludes costs and taxes and is
 * only computed when the listing's price factor is known; foreign currencies are not converted.
 * With venue capabilities the review also lists {@link OrderFormRules} findings. A follow-up order
 * is reviewed on its own: its value is estimated, but cash is not checked because it only becomes
 * active after the first order has been executed.
 */
public final class ReviewOrderDraft {
    public enum Hint {
        NO_REFERENCE_PRICE,
        PRICE_FACTOR_UNKNOWN,
        LIMIT_CROSSES_MARKET,
        STOP_TRIGGERS_IMMEDIATELY,
        EXCEEDS_AVAILABLE_CASH,
        NO_CASH_IN_LISTING_CURRENCY,
        VALID_UNTIL_IN_PAST
    }

    /**
     * Result of a local review; {@code estimatedValue} is empty when it cannot be derived.
     * {@code findings} are empty when no capabilities were given.
     */
    public record Review(OrderDraft draft, Optional<BigDecimal> referencePrice,
                         Optional<BigDecimal> estimatedValue, String currency, List<Hint> hints,
                         List<OrderFormRules.Finding> findings, Optional<Review> followUp) {
        public Review {
            Objects.requireNonNull(draft, "draft");
            referencePrice = referencePrice == null ? Optional.empty() : referencePrice;
            estimatedValue = estimatedValue == null ? Optional.empty() : estimatedValue;
            currency = currency == null ? "" : currency;
            hints = hints == null ? List.of() : List.copyOf(hints);
            findings = findings == null ? List.of() : List.copyOf(findings);
            followUp = followUp == null ? Optional.empty() : followUp;
        }

        public Review(OrderDraft draft, Optional<BigDecimal> referencePrice, Optional<BigDecimal> estimatedValue,
                      String currency, List<Hint> hints) {
            this(draft, referencePrice, estimatedValue, currency, hints, List.of(), Optional.empty());
        }

        /** True when the venue rules reject the draft (or its follow-up) as entered. */
        public boolean rejected() { return !findings.isEmpty(); }
    }

    private final OrderFormRules rules = new OrderFormRules();

    public Review review(OrderDraft draft, MarketDataSnapshot quote, List<AccountCash> cash, LocalDate today) {
        return review(draft, quote, cash, today, null);
    }

    /** Review including venue rules; {@code capabilities} may be null to skip them. */
    public Review review(OrderDraft draft, MarketDataSnapshot quote, List<AccountCash> cash, LocalDate today,
                         OrderCapabilities capabilities) {
        Objects.requireNonNull(draft, "draft");
        Review main = single(draft, quote, cash, today, true);
        Optional<Review> followUp = Optional.ofNullable(draft.followUp())
                .map(next -> single(next, quote, cash, today, false));
        List<OrderFormRules.Finding> findings = capabilities == null ? List.of() : rules.validate(draft, capabilities);
        return new Review(draft, main.referencePrice(), main.estimatedValue(), main.currency(), main.hints(),
                findings, followUp);
    }

    private Review single(OrderDraft draft, MarketDataSnapshot quote, List<AccountCash> cash, LocalDate today,
                          boolean checkCash) {
        List<Hint> hints = new ArrayList<>();
        Optional<BigDecimal> reference = referencePrice(draft, quote);
        if (reference.isEmpty()) hints.add(Hint.NO_REFERENCE_PRICE);
        checkMarketRelation(draft, quote, hints);
        Optional<BigDecimal> value = Optional.empty();
        BigDecimal factor = draft.listing().priceFactor();
        if (reference.isPresent() && factor == null) hints.add(Hint.PRICE_FACTOR_UNKNOWN);
        if (reference.isPresent() && factor != null) {
            value = Optional.of(draft.quantity().multiply(reference.get()).multiply(factor));
        }
        if (checkCash && draft.side() == OrderDraft.Side.BUY) checkCash(draft, value, cash, hints);
        if (draft.validUntil() != null && today != null && draft.validUntil().isBefore(today)) {
            hints.add(Hint.VALID_UNTIL_IN_PAST);
        }
        return new Review(draft, reference, value, draft.listing().currency(), hints);
    }

    /**
     * Use the order's own price for limit and stop orders, otherwise the opposite quote side. OCO
     * orders use the stop, the less favourable of both legs; trailing stops their initial stop.
     */
    static Optional<BigDecimal> referencePrice(OrderDraft draft, MarketDataSnapshot quote) {
        return switch (draft.type()) {
            case LIMIT, STOP_LIMIT -> Optional.of(draft.limit());
            case STOP, OCO -> Optional.of(draft.stop());
            case MARKET -> marketSide(draft.side(), quote);
            case TRAILING_STOP -> trailingStart(draft, quote);
        };
    }

    /** A trailing stop starts at the side it would trade against: sell from the bid, buy from the ask. */
    private static Optional<BigDecimal> trailingStart(OrderDraft draft, MarketDataSnapshot quote) {
        if (quote == null) return Optional.empty();
        Optional<MarketDataSnapshot.Quote> start = draft.side() == OrderDraft.Side.SELL ? quote.bid() : quote.ask();
        return start.or(quote::last).map(value -> draft.trailingOffset().initialStop(draft.side(), value.price()));
    }

    private static Optional<BigDecimal> marketSide(OrderDraft.Side side, MarketDataSnapshot quote) {
        if (quote == null) return Optional.empty();
        Optional<MarketDataSnapshot.Quote> preferred = side == OrderDraft.Side.BUY ? quote.ask() : quote.bid();
        return preferred.or(quote::last).map(MarketDataSnapshot.Quote::price);
    }

    private static void checkMarketRelation(OrderDraft draft, MarketDataSnapshot quote, List<Hint> hints) {
        if (quote == null) return;
        boolean buy = draft.side() == OrderDraft.Side.BUY;
        Optional<BigDecimal> ask = quote.ask().map(MarketDataSnapshot.Quote::price);
        Optional<BigDecimal> bid = quote.bid().map(MarketDataSnapshot.Quote::price);
        if (draft.type() == OrderDraft.Type.LIMIT || draft.type() == OrderDraft.Type.OCO) {
            boolean crosses = buy ? ask.filter(value -> draft.limit().compareTo(value) >= 0).isPresent()
                    : bid.filter(value -> draft.limit().compareTo(value) <= 0).isPresent();
            if (crosses) hints.add(Hint.LIMIT_CROSSES_MARKET);
        }
        if (draft.type() == OrderDraft.Type.STOP || draft.type() == OrderDraft.Type.STOP_LIMIT
                || draft.type() == OrderDraft.Type.OCO) {
            Optional<BigDecimal> last = quote.last().map(MarketDataSnapshot.Quote::price);
            boolean triggers = buy ? last.filter(value -> draft.stop().compareTo(value) <= 0).isPresent()
                    : last.filter(value -> draft.stop().compareTo(value) >= 0).isPresent();
            if (triggers) hints.add(Hint.STOP_TRIGGERS_IMMEDIATELY);
        }
    }

    private static void checkCash(OrderDraft draft, Optional<BigDecimal> value, List<AccountCash> cash,
                                  List<Hint> hints) {
        if (value.isEmpty() || cash == null || cash.isEmpty() || draft.listing().currency().isBlank()) return;
        Optional<AccountCash> matching = cash.stream()
                .filter(entry -> entry.amount() != null && draft.listing().currency().equalsIgnoreCase(entry.currency()))
                .findFirst();
        if (matching.isEmpty()) hints.add(Hint.NO_CASH_IN_LISTING_CURRENCY);
        else if (value.get().compareTo(matching.get().amount()) > 0) hints.add(Hint.EXCEEDS_AVAILABLE_CASH);
    }
}
