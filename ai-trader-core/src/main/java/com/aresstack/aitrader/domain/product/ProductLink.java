package com.aresstack.aitrader.domain.product;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;

/**
 * One security and the one that moves it: for a warrant, a knock-out or a certificate the share or index behind it
 * together with the terms of the product. A share is about itself.
 *
 * @param instrument     the security asked for, as completely as it is known
 * @param state          how much is known about what moves it
 * @param underlying     what moves the product; present exactly when the state is {@link State#KNOWN}
 * @param listing        the venue to read the underlying's price from, in the currency of strike and barrier where
 *                       the underlying trades in it; empty while no venue is known
 * @param candidates     what the product may refer to while the answer is open; only the user decides between them
 * @param terms          kind, direction, strike, barrier, ratio and dates. The issuer moves strike and barrier of a
 *                       knock-out without end from day to day, so they are as old as {@code asOf}
 * @param lastTradingDay last day the product is traded, where the source states it
 * @param chosen         whether the user named the underlying
 * @param asOf           when the terms were read
 */
public record ProductLink(Instrument instrument, State state, Optional<Instrument> underlying, Optional<Listing> listing,
                          List<Instrument> candidates, Optional<DerivativeTerms> terms, Optional<LocalDate> lastTradingDay,
                          boolean chosen, Optional<Instant> asOf) {
    public enum State {
        /** A share, an index, a fund: nothing else moves it. */
        ITSELF,
        /** Not looked up yet; the answer follows. {@link #product()} tells whether it is a product at all. */
        SEARCHING,
        /** The underlying is known. */
        KNOWN,
        /** Several underlyings fit; the user has to say which one is meant. */
        AMBIGUOUS,
        /** Nobody could tell; asked again later. */
        UNKNOWN
    }

    public ProductLink {
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(state, "state");
        underlying = underlying == null ? Optional.empty() : underlying;
        listing = listing == null ? Optional.empty() : listing;
        candidates = candidates == null ? List.of() : List.copyOf(candidates);
        terms = terms == null ? Optional.empty() : terms;
        lastTradingDay = lastTradingDay == null ? Optional.empty() : lastTradingDay;
        asOf = asOf == null ? Optional.empty() : asOf;
        if ((state == State.KNOWN) != underlying.isPresent()) {
            throw new IllegalArgumentException("Exactly a known link names its underlying.");
        }
    }

    /** A security nothing else moves. */
    public static ProductLink itself(Instrument instrument) {
        return blank(instrument, State.ITSELF);
    }

    /** A security nobody has looked up yet. */
    public static ProductLink searching(Instrument instrument) {
        return blank(instrument, State.SEARCHING);
    }

    private static ProductLink blank(Instrument instrument, State state) {
        return new ProductLink(instrument, state, Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty(),
                false, Optional.empty());
    }

    /** The security it is about: what moves the product, and the security itself while that is not known. */
    public Instrument subject() {
        return underlying.orElse(instrument);
    }

    public boolean known() {
        return state == State.KNOWN;
    }

    /** Whether the security follows another one, even while that one is not known yet. */
    public boolean product() {
        return state == State.KNOWN || state == State.AMBIGUOUS
                || state != State.ITSELF && (ProductKinds.derived(instrument) || type() != ProductType.UNKNOWN);
    }

    public ProductType type() {
        return terms.map(DerivativeTerms::type).orElse(ProductType.UNKNOWN);
    }

    /**
     * The last day that counts for whoever holds it: the last trading day, else the day the payout is determined,
     * else the maturity. Empty for a product without end and while the dates are not known.
     */
    public Optional<LocalDate> lastDay() {
        return lastTradingDay.or(() -> terms.map(DerivativeTerms::valuationDate)).or(() -> terms.map(DerivativeTerms::maturity));
    }

    /** Calendar days to the {@link #lastDay()}, negative once it has passed. */
    public OptionalLong daysLeft(LocalDate today) {
        return lastDay().map(day -> OptionalLong.of(ChronoUnit.DAYS.between(today, day))).orElseGet(OptionalLong::empty);
    }

    /** Whether the product has run out. */
    public boolean ended(LocalDate today) {
        return daysLeft(today).orElse(0) < 0;
    }

    /** Whether the terms are known and name no last day, as for most knock-outs. */
    public boolean endless() {
        return type() != ProductType.UNKNOWN && lastDay().isEmpty();
    }

    /** The same link about a security of which more is known. */
    public ProductLink with(Instrument completed) {
        return new ProductLink(completed, state, underlying, listing, candidates, terms, lastTradingDay, chosen, asOf);
    }

    /** The same link with the terms as they were read; {@code readAt} is null for terms a search only mentioned. */
    public ProductLink withTerms(DerivativeTerms latest, Optional<LocalDate> lastTraded, Instant readAt) {
        return new ProductLink(instrument, state, underlying, listing, candidates, Optional.of(latest), lastTraded, chosen, Optional.ofNullable(readAt));
    }

    /** The same link with its underlying found. */
    public ProductLink to(Instrument subject, Optional<Listing> venue) {
        return new ProductLink(instrument, State.KNOWN, Optional.of(subject), venue, List.of(), terms, lastTradingDay, chosen, asOf);
    }

    /** The same link with the underlying the user named. */
    public ProductLink decided(Instrument subject) {
        return new ProductLink(instrument, State.KNOWN, Optional.of(subject), Optional.empty(), List.of(), terms, lastTradingDay, true, asOf);
    }

    /** The same link with several securities it may refer to. */
    public ProductLink between(List<Instrument> possible) {
        return new ProductLink(instrument, State.AMBIGUOUS, Optional.empty(), Optional.empty(), possible, terms, lastTradingDay, false, asOf);
    }

    /** The same link after nobody could name the underlying. */
    public ProductLink unanswered() {
        return new ProductLink(instrument, State.UNKNOWN, Optional.empty(), Optional.empty(), List.of(), terms, lastTradingDay, false, asOf);
    }
}
