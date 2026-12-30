package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Candle;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import com.aresstack.aitrader.domain.practice.PracticeLedger;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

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

    private final PracticeBroker broker;
    /** Listing of the underlying by product; an empty value was looked for in vain. */
    private final Map<String, Optional<Listing>> underlyings = new ConcurrentHashMap<>();
    private final Map<AccountId, LocalDate> completed = new HashMap<>();
    private Instant often = Instant.EPOCH;
    private Instant seldom = Instant.EPOCH;

    PracticeUpkeep(PracticeBroker broker) {
        this.broker = broker;
    }

    /** Underlyings whose price has to be followed for a barrier. */
    Collection<Listing> underlyings() {
        return underlyings.values().stream().flatMap(Optional::stream).toList();
    }

    /** @return the accounts whose figures changed */
    Set<AccountId> run(PracticeMarket market, Instant now, List<PracticeEvent> events) {
        Set<AccountId> changed = new LinkedHashSet<>();
        boolean closer = Duration.between(often, now).abs().compareTo(OFTEN) >= 0;
        boolean thorough = Duration.between(seldom, now).abs().compareTo(SELDOM) >= 0;
        if (closer) often = now;
        if (thorough) seldom = now;
        Set<String> products = new java.util.HashSet<>();
        for (AccountId account : broker.accounts()) {
            for (PracticeInstrument held : broker.with(account, PracticeUpkeep::heldInstruments).orElse(List.of())) {
                try {
                    PracticeInstrument known = closer ? terms(market, account, held, now) : held;
                    if (known.terms() == null) continue;
                    if (known.terms().type().hasBarrier() && known.terms().barrier() != null) {
                        products.add(known.instrument().id());
                        if (thorough) underlyings.remove(known.instrument().id(), Optional.empty());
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
        underlyings.keySet().retainAll(products);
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

    /** Read the terms of a product once; without them it can neither knock out nor expire. */
    private PracticeInstrument terms(PracticeMarket market, AccountId account, PracticeInstrument held, Instant now) {
        String group = market.feeGroup(held.instrument());
        if (held.terms() != null || !group.equals("WARRANT") && !group.equals("CERTIFICATE")) return held;
        if (held.termsReadAt() != null && Duration.between(held.termsReadAt(), now).compareTo(SELDOM) < 0) return held;
        DerivativeTerms terms = null;
        try {
            terms = market.terms(held.instrument()).orElse(null);
        } catch (RuntimeException unreachable) {
            // Asked again in an hour.
        }
        DerivativeTerms found = terms;
        Optional<PracticeInstrument> updated = broker.with(account, book -> {
            PracticeInstrument current = book.instrument(held.instrument().id()).orElse(held).withTerms(found, now);
            book.put(current);
            return current;
        });
        broker.changed(account, false);
        return updated.orElse(held);
    }

    private Optional<Listing> underlying(PracticeMarket market, PracticeInstrument product) {
        return underlyings.computeIfAbsent(product.instrument().id(), id -> {
            try {
                return market.underlying(product.terms());
            } catch (RuntimeException unreachable) {
                return Optional.empty();
            }
        });
    }

    private boolean knockedOut(PracticeMarket market, AccountId account, PracticeInstrument product, Instant now, List<PracticeEvent> events) {
        Listing listing = underlying(market, product).orElse(null);
        if (listing == null) return false;
        Instant bought = broker.with(account, book -> {
            PracticeLedger.Holding holding = book.ledger().holdings().get(product.instrument().id());
            return holding == null ? null : holding.since();
        }).orElse(null);
        if (bought == null) return false;
        Instant from = product.watchedUntil() == null || product.watchedUntil().isBefore(bought) ? bought : product.watchedUntil();
        TradingCalendar calendar = market.calendar(listing.exchangeId());
        Instant until = now;
        if (PracticeBroker.unwatched(from, now, calendar)) {
            PracticeMarket.Candles history = market.candles(listing, from, now).orElse(null);
            if (history == null) return false;
            for (Candle candle : history.candles()) {
                if (candle.time().isBefore(from)) continue;
                BigDecimal extreme = product.terms().type().gainsWhenUnderlyingRises() ? candle.low() : candle.high();
                if (touched(product.terms(), extreme)) return knockOut(account, product, extreme, candle.time(), true, events);
            }
        } else if (broker.quoted(listing)) {
            Sourced<BigDecimal> last = PracticeBroker.quote(market, listing).last();
            boolean usable = last.fresh().isPresent() && last.asOf() != null && !last.asOf().isBefore(bought);
            if (usable && touched(product.terms(), last.value())) return knockOut(account, product, last.value(), last.asOf(), false, events);
            // Without a fresh price the time stays unwatched and is caught up from the candles.
            if (last.fresh().isEmpty() && calendar.inSession(now)) until = from;
        } else {
            until = from;
        }
        Instant watched = until;
        broker.with(account, book -> {
            book.instrument(product.instrument().id()).ifPresent(current -> book.put(current.watchedUntil(watched)));
            return true;
        });
        return false;
    }

    private static boolean touched(DerivativeTerms terms, BigDecimal price) {
        int relation = price.compareTo(terms.barrier());
        return terms.type().gainsWhenUnderlyingRises() ? relation <= 0 : relation >= 0;
    }

    private boolean knockOut(AccountId account, PracticeInstrument product, BigDecimal price, Instant at, boolean caughtUp, List<PracticeEvent> events) {
        DerivativeTerms terms = product.terms();
        BigDecimal residual = terms.minimumAmount() == null ? BigDecimal.ZERO : euros(terms.minimumAmount(), product).orElse(BigDecimal.ZERO);
        String note = "Der Basiswert hat die Knock-out-Schwelle " + plain(terms.barrier()) + " mit " + plain(price) + " berührt. "
                + (residual.signum() > 0 ? "Es bleibt der Restwert." : "Das Produkt ist wertlos.") + (caughtUp ? " Nachträglich anhand der Kerzen festgestellt." : "");
        return end(account, product, PracticeBooking.Kind.KNOCK_OUT, residual, at, note, events);
    }

    private boolean expired(PracticeMarket market, AccountId account, PracticeInstrument product, Instant now, List<PracticeEvent> events) {
        DerivativeTerms terms = product.terms();
        LocalDate last = terms.valuationDate() != null ? terms.valuationDate() : terms.maturity();
        LocalDate today = broker.today();
        if (last == null || !today.isAfter(last)) return false;
        Instant at = last.atTime(LocalTime.of(20, 0)).atZone(broker.zone()).toInstant();
        Listing underlying = market.underlying(terms).orElse(null);
        if (underlying != null) {
            Optional<BigDecimal> close = market.days(underlying, last.minusDays(7)).flatMap(candles -> closeOn(candles, last, market.calendar(underlying.exchangeId()).zone()));
            Optional<BigDecimal> payout = close.flatMap(price -> market.payout(terms, price))
                    .flatMap(amount -> euros(new Money(amount, terms.settlementCurrency().isBlank() ? "EUR" : terms.settlementCurrency()), product));
            if (payout.isPresent()) {
                return end(account, product, PracticeBooking.Kind.EXPIRY, payout.get(), at, "Fällig am " + PracticeText.DAY.format(last)
                        + ", Basiswert bei " + plain(close.orElseThrow()) + ".", events);
            }
            if (close.isEmpty() && !today.isAfter(last.plusDays(WAIT_DAYS))) return false;
        }
        PracticeInstrument.Price known = product.price();
        BigDecimal perPiece = known == null ? BigDecimal.ZERO : euros(new Money(known.bid(), product.currency()), product).orElse(BigDecimal.ZERO);
        return end(account, product, PracticeBooking.Kind.EXPIRY, perPiece, at, "Fällig am " + PracticeText.DAY.format(last)
                + ". Die Auszahlung ließ sich nicht berechnen, angesetzt ist der letzte Geldkurs.", events);
    }

    private boolean end(AccountId account, PracticeInstrument product, PracticeBooking.Kind kind, BigDecimal payout, Instant at, String note,
                        List<PracticeEvent> events) {
        broker.with(account, book -> events.addAll(book.end(product, kind, payout, at, note)));
        broker.changed(account, true);
        return true;
    }

    private Optional<BigDecimal> euros(Money amount, PracticeInstrument product) {
        if (amount.currency().equals("EUR")) return Optional.of(amount.amount());
        return broker.pricing().perEuro(amount.currency()).filter(rate -> rate.signum() > 0)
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
            if (group.equals("WARRANT") || group.equals("CERTIFICATE")) continue;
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
        for (PracticeInstrument instrument : broker.with(account, book -> List.copyOf(book.snapshot().instruments().values())).orElse(List.of())) {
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
