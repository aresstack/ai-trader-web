package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import com.aresstack.aitrader.domain.practice.PracticeLedger;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What happens to the positions of a practice account without an order: a product knocks out or
 * reaches its last day, a share pays a dividend, a day ends. Runs on the broker's worker; every
 * change goes through the books in one step.
 */
final class PracticeUpkeep {
    private static final Duration OFTEN = Duration.ofSeconds(30);
    private static final Duration SELDOM = Duration.ofHours(1);
    /** A dividend a source reports late is still booked within this time. */
    private static final int LATE_DAYS = 40;
    /** So long an expired product waits for the closing price of its underlying. */
    private static final int WAIT_DAYS = 3;
    /** After this time the issuer's prices show whether a touched barrier has ended a product. */
    private static final Duration AFTERMATH = Duration.ofSeconds(45);
    /** The same at a venue whose quotes arrive late. */
    private static final Duration LATE_AFTERMATH = Duration.ofMinutes(20);
    /** An issuer takes a worthless product back for a tenth of a cent. */
    private static final BigDecimal NOTHING = new BigDecimal("0.005");

    /** A position of one account. */
    private record Position(AccountId account, String instrumentId) {
    }

    /**
     * The underlying has reached a barrier.
     *
     * @param seen when it was noticed, which is later than {@code at} when the program was off
     */
    private record Touch(BigDecimal price, Instant at, boolean caughtUp, Instant seen) {
    }

    private final PracticeBroker broker;
    /** Where the underlying of a product with a barrier is quoted, by product. */
    private final Map<String, Listing> underlyings = new ConcurrentHashMap<>();
    /** Barriers that were reached while it is not clear yet whether the product has ended. */
    private final Map<Position, Touch> touches = new HashMap<>();
    /** The price of the underlying, by its time, that turned out not to have ended a product. */
    private final Map<Position, Instant> survived = new HashMap<>();
    /** When candles that could not be read are asked for again. */
    private final Map<Position, Instant> retryAt = new HashMap<>();
    private final Map<Position, Integer> attempts = new HashMap<>();
    private final Map<AccountId, LocalDate> completed = new HashMap<>();
    private Instant often = Instant.EPOCH;
    private Instant seldom = Instant.EPOCH;

    PracticeUpkeep(PracticeBroker broker) {
        this.broker = broker;
    }

    /** Underlyings whose price has to be followed for a barrier. */
    Collection<Listing> underlyings() {
        return List.copyOf(underlyings.values());
    }

    /** The market may know more than before: nothing that was looked for in vain rests any longer. */
    void lookAgain() {
        often = Instant.EPOCH;
        seldom = Instant.EPOCH;
        retryAt.clear();
    }

    /** @return the accounts whose figures changed */
    Set<AccountId> run(PracticeMarket market, Instant now, List<PracticeEvent> events) {
        Set<AccountId> changed = new LinkedHashSet<>();
        boolean closer = Duration.between(often, now).abs().compareTo(OFTEN) >= 0;
        boolean thorough = Duration.between(seldom, now).abs().compareTo(SELDOM) >= 0;
        if (closer) often = now;
        if (thorough) seldom = now;
        Set<String> barriers = new java.util.HashSet<>();
        Set<Position> positions = new java.util.HashSet<>();
        for (AccountId account : broker.accounts()) {
            for (PracticeInstrument held : broker.with(account, PracticeUpkeep::heldInstruments).orElse(List.of())) {
                try {
                    PracticeInstrument known = closer ? known(market, account, held, now) : held;
                    if (known.terms() == null) continue;
                    if (watched(known.terms())) {
                        barriers.add(known.instrument().id());
                        positions.add(new Position(account, known.instrument().id()));
                        if (knockedOut(market, account, known, now, events)) changed.add(account);
                    }
                    if (closer && expired(market, account, known, now, events)) changed.add(account);
                } catch (RuntimeException unexpected) {
                    PracticeBroker.warn("A product of the practice account could not be looked after.", unexpected);
                }
            }
            if (thorough && dividends(market, account, now, events)) changed.add(account);
            if (thorough) missingDays(market, account);
            if (closer && broker.with(account, book -> usedAccount(book) && book.day(broker.today(), total(book))).orElse(false)) {
                broker.changed(account, false);
            }
        }
        underlyings.keySet().retainAll(barriers);
        touches.keySet().retainAll(positions);
        survived.keySet().retainAll(positions);
        retryAt.keySet().retainAll(positions);
        attempts.keySet().retainAll(positions);
        return changed;
    }

    private BigDecimal total(PracticeBook book) {
        return book.ledger().cash().add(book.positionsValue(broker.pricing()));
    }

    /** An account nobody has traded in needs no history of days. */
    private static boolean usedAccount(PracticeBook book) {
        return book.bookings().size() > 1;
    }

    private static List<PracticeInstrument> heldInstruments(PracticeBook book) {
        return book.ledger().holdings().keySet().stream().flatMap(id -> book.instrument(id).stream()).toList();
    }

    // ── Products ────────────────────────────────────────────────

    private static boolean watched(DerivativeTerms terms) {
        return terms.type().hasBarrier() && terms.barrier() != null;
    }

    /**
     * Take over what is known about a product by now; without its terms it can neither knock out nor expire. They are
     * often found out after the purchase only, and the barrier of a product without end is another one every day.
     */
    private PracticeInstrument known(PracticeMarket market, AccountId account, PracticeInstrument held, Instant now) {
        PracticeMarket.Product product;
        try {
            product = market.product(held.instrument()).orElse(null);
        } catch (RuntimeException unreachable) {
            product = null;
        }
        if (product == null) return held;
        DerivativeTerms terms = product.terms();
        if (watched(terms)) product.underlying().ifPresent(listing -> underlyings.put(held.instrument().id(), listing));
        if (terms.equals(held.terms())) return held;
        PracticeInstrument updated = broker.with(account, book -> {
            PracticeInstrument current = book.instrument(held.instrument().id()).orElse(held).withTerms(terms, now);
            book.put(current);
            return current;
        }).orElse(held);
        broker.changed(account, false);
        return updated;
    }

    private boolean knockedOut(PracticeMarket market, AccountId account, PracticeInstrument product, Instant now, List<PracticeEvent> events) {
        Listing underlying = underlyings.get(product.instrument().id());
        if (underlying == null) return false;
        Position position = new Position(account, product.instrument().id());
        Touch touch = touches.get(position);
        if (touch == null) touch = touch(market, account, product, underlying, now);
        if (touch == null) return false;
        touches.put(position, touch);
        BigDecimal residual = residual(market, product.terms(), touch.at());
        Boolean ended = residual.signum() > 0 ? Boolean.TRUE : ended(market, product, touch, now);
        if (ended == null) return false;
        touches.remove(position);
        if (!ended) {
            survived.put(position, touch.at());
            watchedUntil(account, product, now);
            return false;
        }
        String note = "Der Basiswert hat die Knock-out-Schwelle " + plain(product.terms().barrier()) + " mit " + plain(touch.price()) + " berührt. "
                + (residual.signum() > 0 ? "Ausgezahlt wird der Restwert." : "Das Produkt ist wertlos.")
                + (touch.caughtUp() ? " Nachträglich anhand der Kerzen festgestellt." : "");
        return end(account, product, PracticeBooking.Kind.KNOCK_OUT, residual, touch.at(), note, events);
    }

    /** Look for the barrier in the time since the last look; {@code null} when it was not reached. */
    private Touch touch(PracticeMarket market, AccountId account, PracticeInstrument product, Listing underlying, Instant now) {
        Instant bought = broker.with(account, book -> {
            PracticeLedger.Holding holding = book.ledger().holdings().get(product.instrument().id());
            return holding == null ? null : holding.since();
        }).orElse(null);
        if (bought == null) return null;
        Position position = new Position(account, product.instrument().id());
        Instant from = product.watchedUntil() == null || product.watchedUntil().isBefore(bought) ? bought : product.watchedUntil();
        TradingCalendar calendar = market.calendar(underlying.exchangeId());
        Sourced<BigDecimal> last = broker.quoted(underlying) ? PracticeBroker.quote(market, underlying).last() : null;
        boolean arriving = last != null && last.fresh().isPresent();
        boolean gap = PracticeBroker.unwatched(from, now, calendar);
        if (gap && !retryAt.getOrDefault(position, Instant.EPOCH).isAfter(now)) {
            Optional<PracticeMarket.Candles> history = history(market, underlying, from, now);
            if (history.isPresent()) {
                for (Candle candle : history.get().candles()) {
                    if (candle.time().isBefore(from)) continue;
                    BigDecimal extreme = product.terms().type().gainsWhenUnderlyingRises() ? candle.low() : candle.high();
                    if (touched(product.terms(), extreme)) return new Touch(extreme, candle.time(), true, now);
                }
                watchedUntil(account, product, now);
                return null;
            }
            retryAt.put(position, now.plus(PracticeBroker.RETRY));
            if (arriving) attempts.merge(position, 1, Integer::sum);
        }
        if (arriving) {
            Instant made = made(last, now);
            boolean news = !made.isBefore(bought) && made.isAfter(survived.getOrDefault(position, Instant.EPOCH));
            if (news && touched(product.terms(), last.value())) return new Touch(last.value(), made, false, now);
            // Where no candles are to be had, the gap is left open after a few attempts.
            if (gap && attempts.getOrDefault(position, 0) < PracticeBroker.HISTORY_ATTEMPTS) return null;
        } else if (gap || calendar.inSession(now)) {
            // Without a fresh price the time stays unwatched and is caught up from the candles.
            return null;
        }
        watchedUntil(account, product, now);
        return null;
    }

    private static Optional<PracticeMarket.Candles> history(PracticeMarket market, Listing underlying, Instant from, Instant now) {
        try {
            return market.candles(underlying, from, now);
        } catch (RuntimeException unreachable) {
            return Optional.empty();
        }
    }

    /** When a price arose; one without a time of its own is as old as the prices of its venue usually are. */
    private static Instant made(Sourced<BigDecimal> price, Instant now) {
        return price.asOf() != null ? price.asOf() : price.quality() == DataQuality.DELAYED ? now.minus(OrderWatch.USUAL_DELAY) : now;
    }

    private void watchedUntil(AccountId account, PracticeInstrument product, Instant now) {
        attempts.remove(new Position(account, product.instrument().id()));
        broker.with(account, book -> {
            book.instrument(product.instrument().id()).ifPresent(current -> book.put(current.watchedUntil(now)));
            return true;
        });
    }

    /**
     * Whether a product without a residual value has ended with the touch; {@code null} while that is not clear.
     * An issuer still pays for one that lives. Then another barrier counts than the one known here, or the prices of
     * another venue: a total loss that did not happen must not be booked.
     */
    private static Boolean ended(PracticeMarket market, PracticeInstrument product, Touch touch, Instant now) {
        Sourced<BigDecimal> bid = PracticeBroker.quote(market, product.listing()).bid();
        Duration aftermath = bid.quality() == DataQuality.DELAYED ? LATE_AFTERMATH : AFTERMATH;
        Instant clear = touch.at().plus(AFTERMATH);
        boolean later = bid.asOf() != null && !bid.asOf().isBefore(clear);
        if (later && bid.known().filter(price -> price.compareTo(NOTHING) > 0).isPresent()) return false;
        // Its own venue must have been open long enough for a new price to arrive.
        boolean chance = OrderWatch.openBetween(market.calendar(product.listing().exchangeId()), clear, now.minus(aftermath))
                && !now.isBefore(touch.seen().plus(AFTERMATH));
        return chance ? Boolean.TRUE : null;
    }

    /** What is left per piece in euros when the barrier is hit: its distance from the strike, and nothing where both are the same. */
    private BigDecimal residual(PracticeMarket market, DerivativeTerms terms, Instant at) {
        BigDecimal promised = terms.minimumAmount() == null ? BigDecimal.ZERO : euros(market, terms.minimumAmount(), at).orElse(BigDecimal.ZERO);
        if (terms.strike() == null || terms.ratio() == null) return promised;
        BigDecimal distance = terms.type().gainsWhenUnderlyingRises() ? terms.barrier().subtract(terms.strike()) : terms.strike().subtract(terms.barrier());
        if (distance.signum() <= 0) return promised;
        String currency = terms.needsFx() ? terms.underlyingCurrency() : terms.settlementCurrency().isBlank() ? "EUR" : terms.settlementCurrency();
        return euros(market, new Money(distance.multiply(terms.ratio()), currency), at).orElse(BigDecimal.ZERO).max(promised);
    }

    private static boolean touched(DerivativeTerms terms, BigDecimal price) {
        int relation = price.compareTo(terms.barrier());
        return terms.type().gainsWhenUnderlyingRises() ? relation <= 0 : relation >= 0;
    }

    private boolean expired(PracticeMarket market, AccountId account, PracticeInstrument product, Instant now, List<PracticeEvent> events) {
        DerivativeTerms terms = product.terms();
        LocalDate last = terms.valuationDate() != null ? terms.valuationDate() : terms.maturity();
        LocalDate today = broker.today();
        if (last == null || !today.isAfter(last)) return false;
        Instant at = last.atTime(LocalTime.of(20, 0)).atZone(broker.zone()).toInstant();
        Listing underlying = market.product(product.instrument()).flatMap(PracticeMarket.Product::underlying).orElse(null);
        if (underlying != null) {
            Optional<BigDecimal> close = market.days(underlying, last.minusDays(7)).flatMap(candles -> closeOn(candles, last, market.calendar(underlying.exchangeId()).zone()));
            Optional<BigDecimal> payout = close.flatMap(price -> market.payout(terms, price, last))
                    .flatMap(amount -> euros(market, new Money(amount, terms.settlementCurrency().isBlank() ? "EUR" : terms.settlementCurrency()), at));
            if (payout.isPresent()) {
                return end(account, product, PracticeBooking.Kind.EXPIRY, payout.get(), at, "Fällig am " + PracticeText.DAY.format(last)
                        + ", Basiswert bei " + plain(close.orElseThrow()) + ".", events);
            }
            if (close.isEmpty() && !today.isAfter(last.plusDays(WAIT_DAYS))) return false;
        }
        PracticeInstrument.Price known = product.price();
        BigDecimal perPiece = known == null ? BigDecimal.ZERO : euros(market, new Money(known.bid(), product.currency()), at).orElse(BigDecimal.ZERO);
        return end(account, product, PracticeBooking.Kind.EXPIRY, perPiece, at, "Fällig am " + PracticeText.DAY.format(last)
                + ". Die Auszahlung ließ sich nicht berechnen, angesetzt ist der letzte Geldkurs.", events);
    }

    private boolean end(AccountId account, PracticeInstrument product, PracticeBooking.Kind kind, BigDecimal payout, Instant at, String note,
                        List<PracticeEvent> events) {
        broker.with(account, book -> events.addAll(book.end(product, kind, payout, at, note)));
        broker.changed(account, true);
        return true;
    }

    private Optional<BigDecimal> euros(PracticeMarket market, Money amount, Instant at) {
        if (amount.currency().equals("EUR")) return Optional.of(amount.amount());
        return broker.rate(market, amount.currency(), at).filter(rate -> rate.signum() > 0)
                .map(rate -> amount.amount().divide(rate, MathContext.DECIMAL64));
    }

    private static Optional<BigDecimal> closeOn(List<Candle> candles, LocalDate day, ZoneId zone) {
        return candles.stream().filter(candle -> !LocalDate.ofInstant(candle.time(), zone).isAfter(day))
                .reduce((first, second) -> second).map(Candle::close);
    }

    private static String plain(BigDecimal value) {
        return new java.text.DecimalFormat("#,##0.00##", java.text.DecimalFormatSymbols.getInstance(java.util.Locale.GERMANY)).format(value);
    }

    // ── Shares ──────────────────────────────────────────────────

    private boolean dividends(PracticeMarket market, AccountId account, Instant now, List<PracticeEvent> events) {
        LocalDate today = broker.today();
        LocalDate after = today.minusDays(LATE_DAYS);
        boolean booked = false;
        for (PracticeInstrument share : broker.with(account, book -> book.snapshot().instruments().values().stream()
                .filter(entry -> entry.terms() == null).toList()).orElse(List.of())) {
            String group = market.feeGroup(share.instrument());
            if (ProductType.issued(group)) continue;
            List<PracticeMarket.Dividend> paid;
            try {
                paid = market.dividends(share.instrument(), share.currency(), after, today);
            } catch (RuntimeException unreachable) {
                continue;
            }
            for (PracticeMarket.Dividend dividend : paid) {
                Instant exDay = dividend.exDay().atStartOfDay(broker.zone()).toInstant();
                boolean added = broker.with(account, book -> {
                    if (book.dividendBooked(share.instrument().id(), dividend.exDay(), broker.zone())) return false;
                    Optional<PracticeEvent> event = book.dividend(share, book.heldAt(share.instrument().id(), exDay), dividend, exDay, broker.pricing());
                    event.ifPresent(events::add);
                    return event.isPresent();
                }).orElse(false);
                if (!added) continue;
                broker.changed(account, true);
                booked = true;
            }
        }
        return booked;
    }

    // ── Days ────────────────────────────────────────────────────

    /** Fill the days on which the program was off, and correct the last one to its closing prices. */
    private void missingDays(PracticeMarket market, AccountId account) {
        LocalDate yesterday = broker.today().minusDays(1);
        if (yesterday.equals(completed.get(account))) return;
        List<com.aresstack.aitrader.domain.practice.PracticeDay> known = broker.with(account, PracticeBook::days).orElse(List.of());
        LocalDate last = known.stream().map(com.aresstack.aitrader.domain.practice.PracticeDay::day).filter(day -> !day.isAfter(yesterday))
                .reduce((first, second) -> second).orElse(null);
        if (last == null) return;
        Map<String, List<Candle>> closes = new HashMap<>();
        for (PracticeInstrument instrument : broker.with(account, book -> book.heldSince(last, broker.zone())).orElse(List.of())) {
            Optional<List<Candle>> candles;
            try {
                candles = market.days(instrument.listing(), last.minusDays(7));
            } catch (RuntimeException unreachable) {
                candles = Optional.empty();
            }
            candles.ifPresent(list -> closes.put(instrument.instrument().id(), list));
        }
        boolean complete = true;
        for (LocalDate day = last; !day.isAfter(yesterday); day = day.plusDays(1)) {
            if (day.getDayOfWeek().getValue() > 5) continue;
            LocalDate date = day;
            boolean found = broker.with(account, book -> {
                Optional<BigDecimal> value = book.valueAt(date, broker.zone(), (instrument, wanted) ->
                        closeOn(closes.getOrDefault(instrument.instrument().id(), List.of()), wanted,
                                market.calendar(instrument.listing().exchangeId()).zone()), broker.pricing());
                value.ifPresent(amount -> book.day(date, amount));
                return value.isPresent();
            }).orElse(true);
            complete &= found;
        }
        broker.changed(account, false);
        if (complete) completed.put(account, yesterday);
    }
}
