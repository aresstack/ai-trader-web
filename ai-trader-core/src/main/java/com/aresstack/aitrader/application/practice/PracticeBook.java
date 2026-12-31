package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.application.port.OrderTradingPort.OrderRejectedException;
import com.aresstack.aitrader.application.trading.cost.DirectTrading;
import com.aresstack.aitrader.application.trading.cost.OrderOutlook;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.OrderChange;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.practice.OrderConditions;
import com.aresstack.aitrader.domain.practice.PracticeAccount;
import com.aresstack.aitrader.domain.practice.PracticeAccounts;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeDay;
import com.aresstack.aitrader.domain.practice.PracticeFees;
import com.aresstack.aitrader.domain.practice.PracticeInstrument;
import com.aresstack.aitrader.domain.practice.PracticeLedger;
import com.aresstack.aitrader.domain.practice.PracticeOrder;
import com.aresstack.aitrader.domain.practice.PracticeOrder.State;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.Consumer;

/**
 * Money, pieces and orders of one practice account, and the rules they obey: nothing is bought
 * beyond the cash that is there, nothing is sold that is not held. Knows no clock and no thread
 * and asks nobody for a price; {@link PracticeBroker} calls it under its lock.
 */
final class PracticeBook {
    /** Prices and terms an order needs to be booked; answers at once from what is already known. */
    interface Pricing {
        Optional<BigDecimal> perEuro(String currency);

        /** The rate of the day something happened; what is booked afterwards counts with it. */
        Optional<BigDecimal> perEuro(String currency, Instant at);

        FeeQuote fee(FeeRequest request);

        String feeGroup(com.aresstack.aitrader.domain.Instrument instrument);

        TradingCalendar calendar(String exchangeId);
    }

    /** An execution in euros. */
    record Charge(BigDecimal value, BigDecimal fee, boolean assumed, BigDecimal perEuro) {
    }

    private final AccountId id;
    private String name;
    private final String owner;
    private final Instant opened;
    private final BigDecimal startCapital;
    private PracticeFees fees;
    private final List<PracticeBooking> bookings = new ArrayList<>();
    private final Map<String, PracticeOrder> orders = new LinkedHashMap<>();
    private final Map<String, PracticeInstrument> instruments = new LinkedHashMap<>();
    private final TreeMap<LocalDate, BigDecimal> days = new TreeMap<>();
    private final PracticeLedger ledger;
    private int lastNumber;

    PracticeBook(PracticeAccount stored) {
        this.id = stored.accountId();
        this.name = stored.name();
        this.owner = stored.owner();
        this.opened = stored.opened();
        this.startCapital = stored.startCapital();
        this.fees = stored.fees();
        bookings.addAll(stored.bookings());
        stored.orders().forEach(order -> orders.put(order.id(), order));
        instruments.putAll(stored.instruments());
        stored.days().forEach(day -> days.put(day.day(), day.value()));
        ledger = PracticeLedger.of(bookings);
        lastNumber = stored.lastNumber();
    }

    PracticeAccount snapshot() {
        return new PracticeAccount(id.value(), name, owner, opened, startCapital, fees, bookings, List.copyOf(orders.values()), instruments,
                days(), lastNumber);
    }

    // ── Reading ─────────────────────────────────────────────────

    AccountId id() { return id; }
    String name() { return name; }
    String owner() { return owner; }
    PracticeFees fees() { return fees; }
    PracticeLedger ledger() { return ledger; }
    List<PracticeBooking> bookings() { return List.copyOf(bookings); }
    List<PracticeOrder> orders() { return List.copyOf(orders.values()); }
    Optional<PracticeOrder> order(String orderId) { return Optional.ofNullable(orders.get(orderId)); }
    Optional<PracticeInstrument> instrument(String instrumentId) { return Optional.ofNullable(instruments.get(instrumentId)); }

    Optional<PracticeOrder> byRequest(String requestId) {
        return orders.values().stream().filter(order -> !order.requestId().isEmpty() && order.requestId().equals(requestId)).findFirst();
    }

    List<PracticeOrder> workingOrders() {
        return orders.values().stream().filter(PracticeOrder::working).toList();
    }

    /** Instruments with open pieces or open orders: the ones whose prices matter. */
    List<PracticeInstrument> watched() {
        return instruments.values().stream().filter(entry -> held(entry.instrument().id()).signum() > 0
                || orders.values().stream().anyMatch(order -> order.open() && instrumentOf(order).equals(entry.instrument().id()))).toList();
    }

    BigDecimal held(String instrumentId) {
        return ledger.quantity(instrumentId);
    }

    /** Pieces no open sale has claimed yet. */
    BigDecimal free(String instrumentId, String exceptOrder) {
        BigDecimal claimed = orders.values().stream().filter(order -> order.working() && !order.id().equals(exceptOrder)
                        && order.terms().side() == OrderDraft.Side.SELL && instrumentOf(order).equals(instrumentId))
                .map(order -> order.terms().quantity()).reduce(BigDecimal.ZERO, BigDecimal::add);
        return held(instrumentId).subtract(claimed);
    }

    /**
     * What has to happen to the open sales so that a new one gets its pieces: the newest give theirs up first,
     * and an order that keeps some goes on with those. Empty when enough pieces are free, or when the account
     * does not hold as many at all.
     */
    List<PracticeCheck.Replaced> givingUp(PracticeOrder.Terms sale) {
        String instrumentId = sale.listing().instrumentId();
        if (sale.side() != OrderDraft.Side.SELL || sale.quantity().compareTo(held(instrumentId)) > 0) return List.of();
        BigDecimal missing = sale.quantity().subtract(free(instrumentId, ""));
        List<PracticeCheck.Replaced> result = new ArrayList<>();
        List<PracticeOrder> open = workingOrders();
        for (int i = open.size() - 1; i >= 0 && missing.signum() > 0; i--) {
            PracticeOrder order = open.get(i);
            if (order.terms().side() != OrderDraft.Side.SELL || !instrumentOf(order).equals(instrumentId)) continue;
            BigDecimal given = missing.min(order.terms().quantity());
            result.add(new PracticeCheck.Replaced(order, order.terms().quantity().subtract(given)));
            missing = missing.subtract(given);
        }
        return result;
    }

    /** Money the open purchases will need, fees included, as far as their price can be told. */
    BigDecimal reserved(Pricing pricing, String exceptOrder) {
        BigDecimal sum = BigDecimal.ZERO;
        for (PracticeOrder order : orders.values()) {
            if (!order.working() || order.terms().side() != OrderDraft.Side.BUY || order.id().equals(exceptOrder)) continue;
            PracticeInstrument instrument = instruments.get(instrumentOf(order));
            if (instrument == null) continue;
            // A price of its own is written in the currency of its venue, which need not be the one the position is valued at.
            BigDecimal price = order.conditions().purchasePrice(null);
            if (price != null) instrument = instrument.at(order.terms().listing());
            else price = order.conditions().purchasePrice(instrument.price() == null ? null : instrument.price().bid());
            if (price == null) continue;
            Optional<Charge> charge = charge(order.terms(), instrument, price, order.since(), pricing);
            if (charge.isPresent()) sum = sum.add(charge.get().value()).add(charge.get().fee());
        }
        return sum;
    }

    /** Money a new purchase can use. */
    BigDecimal available(Pricing pricing) {
        return available(pricing, "");
    }

    private BigDecimal available(Pricing pricing, String exceptOrder) {
        return ledger.cash().subtract(reserved(pricing, exceptOrder)).max(BigDecimal.ZERO);
    }

    private static String instrumentOf(PracticeOrder order) {
        return order.terms().listing().instrumentId();
    }

    /** What an execution at a price means in euros; empty while the exchange rate is unknown. */
    Optional<Charge> charge(PracticeOrder.Terms terms, PracticeInstrument instrument, BigDecimal price, Instant at, Pricing pricing) {
        String currency = instrument.currency();
        BigDecimal perEuro = currency.equals("EUR") ? BigDecimal.ONE : pricing.perEuro(currency, at).orElse(null);
        if (perEuro == null || perEuro.signum() <= 0) return Optional.empty();
        BigDecimal volume = terms.quantity().multiply(price).multiply(instrument.factor());
        BigDecimal value = euros(volume, perEuro);
        FeeQuote quote = pricing.fee(new FeeRequest("", "", DirectTrading.names(terms.listing(), instrument.instrument().issuer()), instrument.instrument().issuer(),
                pricing.feeGroup(instrument.instrument()), terms.side(), terms.type(), terms.quantity(), new Money(volume, currency), at, 1));
        Money stated = quote.total().orElse(null);
        if (stated == null) return Optional.of(new Charge(value, fees.of(value), true, perEuro));
        BigDecimal rate = stated.currency().equals("EUR") ? BigDecimal.ONE
                : stated.currency().equals(currency) ? perEuro : pricing.perEuro(stated.currency(), at).orElse(null);
        return Optional.of(rate == null ? new Charge(value, fees.of(value), true, perEuro)
                : new Charge(value, euros(stated.amount(), rate), false, perEuro));
    }

    /**
     * What an order may take at most: its highest price and, where a purchase with a limit is executed at once for less, the
     * fee of that price. The order is worth less then and may be too small to be free.
     *
     * @param market the price an execution now would have; {@code null} when none is known
     */
    Optional<Charge> most(PracticeOrder.Terms terms, PracticeInstrument instrument, BigDecimal price, BigDecimal market, Instant at, Pricing pricing) {
        Optional<Charge> highest = charge(terms, instrument, price, at, pricing);
        boolean atOnce = terms.side() == OrderDraft.Side.BUY && terms.type() == OrderDraft.Type.LIMIT && market != null && market.compareTo(price) < 0;
        if (!atOnce || highest.isEmpty()) return highest;
        return highest.map(most -> charge(terms, instrument, market, at, pricing).filter(now -> now.fee().compareTo(most.fee()) > 0)
                .map(now -> new Charge(most.value(), now.fee(), now.assumed(), most.perEuro())).orElse(most));
    }

    /**
     * Whole pieces that an amount in euros buys, the fee included; zero when it does not reach for one.
     * Empty while the exchange rate is unknown.
     *
     * @param market the price an execution now would have; {@code null} when none is known
     */
    Optional<BigDecimal> affordable(PracticeOrder.Terms purchase, PracticeInstrument instrument, BigDecimal price, BigDecimal market, BigDecimal amount,
                                    Instant at, Pricing pricing) {
        BigDecimal perEuro = instrument.currency().equals("EUR") ? BigDecimal.ONE : pricing.perEuro(instrument.currency()).orElse(null);
        if (perEuro == null || perEuro.signum() <= 0) return Optional.empty();
        BigDecimal piece = price.multiply(instrument.factor()).divide(perEuro, MathContext.DECIMAL64);
        if (piece.signum() <= 0 || amount.signum() <= 0) return Optional.of(BigDecimal.ZERO);
        return Optional.of(new BigDecimal(OrderOutlook.largest(amount.divide(piece, 0, RoundingMode.DOWN).toBigInteger(),
                pieces -> fits(purchase, pieces, instrument, price, market, amount, at, pricing))));
    }

    /** Whether an amount in euros pays for so many pieces with their fee. */
    private boolean fits(PracticeOrder.Terms purchase, BigInteger pieces, PracticeInstrument instrument, BigDecimal price, BigDecimal market,
                         BigDecimal amount, Instant at, Pricing pricing) {
        return most(purchase.pieces(new BigDecimal(pieces)), instrument, price, market, at, pricing)
                .filter(charge -> charge.value().add(charge.fee()).compareTo(amount) <= 0).isPresent();
    }

    /**
     * What comes of an order in the end.
     *
     * @param exit   where the pieces of a purchase are sold again, unless its draft says so itself; {@code null} for none
     * @param market the price an execution now would have; {@code null} when none is known
     */
    OrderOutlook outlook(OrderDraft draft, PracticeExit exit, PracticeInstrument instrument, BigDecimal market, Instant at, Pricing pricing) {
        PracticeOrder.Terms terms = PracticeOrder.Terms.of(draft);
        OrderOutlook.Charges charges = charges(terms, instrument, at, pricing);
        if (terms.side() == OrderDraft.Side.SELL) {
            return OrderOutlook.sale(draft, ledger.costOfNext(terms.listing().instrumentId(), terms.quantity()), market, charges);
        }
        PracticeExit ends = exit != null ? exit : draft.followUp() == null ? new PracticeExit(null, null) : PracticeExit.of(PracticeOrder.Terms.of(draft.followUp()));
        return OrderOutlook.purchase(terms.type(), terms.quantity(), terms.conditions().entry(market), ends.target(), ends.stop(), charges);
    }

    /**
     * How many pieces of a purchase suit the user, by what one trade may lose down to its stop, by what it may tie up, and by the
     * free money.
     *
     * @param price what a piece may cost at most
     * @param entry what it will probably cost
     * @return empty without a stop below the entry, and while the exchange rate is not known
     */
    Optional<PracticeSize> suiting(PracticeOrder.Terms purchase, PracticeInstrument instrument, BigDecimal price, BigDecimal entry, BigDecimal market,
                                   BigDecimal stop, BigDecimal loss, BigDecimal stake, Instant at, Pricing pricing) {
        OrderOutlook.Charges charges = charges(purchase, instrument, at, pricing);
        BigDecimal money = available(pricing);
        Optional<BigDecimal> byStake = OrderOutlook.worth(stake, purchase.type(), entry, charges);
        Optional<BigDecimal> byMoney = affordable(purchase, instrument, price, market, money, at, pricing);
        if (byStake.isEmpty() || byMoney.isEmpty()) return Optional.empty();
        boolean poor = byMoney.get().compareTo(byStake.get()) < 0;
        BigDecimal most = poor ? byMoney.get() : byStake.get();
        // Fewer pieces may cost a fee that more of them do not, so loss and money are looked at once more for the number that is left.
        return OrderOutlook.losing(loss, purchase.type(), entry, stop, charges, most, pieces -> fits(purchase, pieces, instrument, price, market, money, at, pricing))
                .map(pieces -> new PracticeSize(pieces, pieces.compareTo(most) < 0 ? PracticeSize.Limit.LOSS : poor ? PracticeSize.Limit.MONEY : PracticeSize.Limit.STAKE));
    }

    /** What an order for an instrument costs or brings, for any number of pieces at any price. */
    private OrderOutlook.Charges charges(PracticeOrder.Terms order, PracticeInstrument instrument, Instant at, Pricing pricing) {
        return (side, type, quantity, price) -> charge(new PracticeOrder.Terms(order.listing(), side, type, quantity, null, null, null, null, null, null), instrument,
                price, at, pricing).map(charge -> new OrderOutlook.Charge(charge.value(), charge.fee()));
    }

    static BigDecimal euros(BigDecimal amount, BigDecimal perEuro) {
        return amount.divide(perEuro, MathContext.DECIMAL64).setScale(2, RoundingMode.HALF_UP);
    }

    // ── What the user does ──────────────────────────────────────

    /** Why the user would be refused something now, tried out on a copy; empty when it would be accepted. */
    String refusal(Consumer<PracticeBook> wish) {
        try {
            wish.accept(new PracticeBook(snapshot()));
            return "";
        } catch (OrderRejectedException refused) {
            return refused.getMessage();
        }
    }

    /**
     * Accept a new order. A sale takes its pieces from the sales that are still open ({@link #givingUp}), so
     * whoever wants to sell now need not cancel stop and target before.
     *
     * @param exit   where the pieces are to be sold again once this purchase is executed; {@code null} for none
     * @param market the price an execution now would have; {@code null} when none is known
     * @throws OrderRejectedException with the reason in plain German; nothing is stored then
     */
    PracticeOrder place(String requestId, OrderDraft draft, PracticeExit exit, String origin, PracticeInstrument known, BigDecimal market,
                        Instant now, Pricing pricing) {
        PracticeOrder.Terms terms = PracticeOrder.Terms.of(draft);
        List<PracticeOrder.Terms> afterwards = afterwards(draft, exit, market);
        if (known.instrument().isIndex()) {
            throw new OrderRejectedException("Einen Index kann man nicht handeln. Es gibt ETFs, Optionsscheine und Zertifikate darauf.");
        }
        TradingCalendar calendar = pricing.calendar(terms.listing().exchangeId());
        checkValidity(terms, now, calendar);
        if (terms.restriction() != OrderDraft.Restriction.NONE && !calendar.inSession(now)) {
            throw new OrderRejectedException("Eine Order, die sofort ausgeführt werden soll, geht nur während der Handelszeit.");
        }
        // Before any other order gives something up for this one: what is refused must leave the old stop where it is.
        ahead(terms, market);
        PracticeInstrument instrument = instruments.getOrDefault(known.instrument().id(), known);
        // The position is valued at the venue it was bought at; an order elsewhere does not move it yet.
        PracticeInstrument traded = instrument.at(terms.listing());
        for (PracticeCheck.Replaced replaced : givingUp(terms)) {
            PracticeOrder earlier = replaced.order();
            put(replaced.left().signum() == 0 ? earlier.waitingFor("Durch einen neuen Verkauf ersetzt.").with(State.CANCELLED, now)
                    : earlier.pieces(replaced.left(), now));
            if (replaced.left().signum() == 0) dropFollowUps(earlier, now, "Die Order davor wurde ersetzt.");
        }
        cover(terms, OrderConditions.of(draft), traded, market, now, pricing, "");
        PracticeOrder order = new PracticeOrder(nextId(), requestId, "", origin, terms, State.WORKING, null, false, now, now, now, now,
                expiry(terms, now, calendar), List.of(), "");
        orders.put(order.id(), order);
        instruments.putIfAbsent(known.instrument().id(), traded);
        afterwards.forEach(next -> sleep(order, next, now));
        return order;
    }

    /**
     * What is to wait for an order: the one entered to follow it, and the sale at stop or target.
     *
     * @throws OrderRejectedException when stop or target does not fit the price of the purchase
     */
    private static List<PracticeOrder.Terms> afterwards(OrderDraft draft, PracticeExit exit, BigDecimal market) {
        PracticeOrder.Terms terms = PracticeOrder.Terms.of(draft);
        List<PracticeOrder.Terms> waiting = new ArrayList<>();
        if (draft.followUp() != null) {
            waiting.add(PracticeOrder.Terms.of(draft.followUp()));
            fitting(terms, waiting.getFirst(), market);
        }
        PracticeOrder.Terms selling = exit == null ? null : exit.selling(terms, market);
        if (selling != null) waiting.add(selling);
        return waiting;
    }

    /** A sale that waits for a purchase has to make sense at its price; anything else that waits may stand where it likes. */
    private static void fitting(PracticeOrder.Terms purchase, PracticeOrder.Terms sale, BigDecimal market) {
        if (purchase.side() == OrderDraft.Side.BUY && sale.side() == OrderDraft.Side.SELL) PracticeExit.of(sale).around(purchase, market);
    }

    /** An order that waits for the execution of another one. */
    private void sleep(PracticeOrder parent, PracticeOrder.Terms terms, Instant now) {
        PracticeOrder dormant = new PracticeOrder(nextId(), "", parent.id(), parent.origin(), terms, State.DORMANT, null, false, now, now,
                now, now, null, List.of(), "");
        orders.put(dormant.id(), dormant);
    }

    /** @param market the price an execution of this order now would have, at its own venue; {@code null} when none is known */
    PracticeOrder change(String orderId, OrderChange change, BigDecimal market, Instant now, Pricing pricing) {
        PracticeOrder order = openOrder(orderId);
        PracticeOrder.Terms old = order.terms();
        if (change.stop() != null && old.type() == OrderDraft.Type.TRAILING_STOP) {
            throw new OrderRejectedException("Der Stopp einer Trailing-Order folgt dem Kurs von selbst. Für einen anderen Abstand bitte streichen und neu anlegen.");
        }
        PracticeOrder.Terms next;
        try {
            next = new PracticeOrder.Terms(old.listing(), old.side(), old.type(),
                    change.quantity() == null ? old.quantity() : change.quantity(),
                    change.limit() == null ? old.limit() : change.limit(), change.stop() == null ? old.stop() : change.stop(),
                    old.trailingOffset(), change.validUntil() == null ? old.validity() : OrderDraft.Validity.GOOD_TILL_DATE,
                    change.validUntil() == null ? old.validUntil() : change.validUntil(), old.restriction());
            next.draft();
        } catch (IllegalArgumentException contradictory) {
            throw new OrderRejectedException("Diese Werte passen nicht zusammen: Bei einer OCO-Order liegt der Stopp auf der anderen Seite des Kurses als das Limit.");
        }
        TradingCalendar calendar = pricing.calendar(next.listing().exchangeId());
        checkValidity(next, now, calendar);
        PracticeOrder changed = order.changed(next, now, change.validUntil() == null ? order.expiresAt() : expiry(next, now, calendar));
        if (change.limit() != null || change.stop() != null) {
            Optional.ofNullable(orders.get(order.parentId())).filter(parent -> order.state() == State.DORMANT)
                    .ifPresent(parent -> fitting(parent.terms(), next, market));
            followUps(order).forEach(sleeping -> fitting(next, sleeping.terms(), market));
        }
        if (order.working()) cover(next, changed.conditions(), instruments.get(instrumentOf(order)).at(next.listing()), market, now, pricing, order.id());
        if (order.working() && change.stop() != null) ahead(next, market);
        orders.put(orderId, changed);
        for (PracticeOrder sleeping : followUps(order)) {
            // It is about the same pieces, unless the user has given it a number of its own.
            if (same(sleeping.terms().quantity(), old.quantity())) put(sleeping.pieces(next.quantity(), now));
        }
        return changed;
    }

    private static boolean same(BigDecimal left, BigDecimal right) {
        return left.compareTo(right) == 0;
    }

    PracticeOrder cancel(String orderId, Instant now) {
        PracticeOrder cancelled = openOrder(orderId).waitingFor("").with(State.CANCELLED, now);
        orders.put(orderId, cancelled);
        dropFollowUps(cancelled, now, "Die Order davor wurde gestrichen.");
        return cancelled;
    }

    private PracticeOrder openOrder(String orderId) {
        PracticeOrder order = orders.get(orderId);
        if (order == null) throw new OrderRejectedException("Diese Order gibt es im Übungskonto nicht.");
        if (!order.open()) throw new OrderRejectedException("Diese Order ist nicht mehr offen.");
        return order;
    }

    private static void checkValidity(PracticeOrder.Terms terms, Instant now, TradingCalendar calendar) {
        if (terms.validUntil() != null && !calendar.sessionEnd(terms.validUntil()).isAfter(now)) {
            throw new OrderRejectedException("Der letzte Gültigkeitstag ist schon vorbei.");
        }
    }

    /** Refuse an order the account cannot pay for or has no pieces for. */
    private void cover(PracticeOrder.Terms terms, OrderConditions conditions, PracticeInstrument instrument, BigDecimal market,
                       Instant now, Pricing pricing, String exceptOrder) {
        String instrumentId = terms.listing().instrumentId();
        if (terms.side() == OrderDraft.Side.SELL) {
            BigDecimal held = held(instrumentId);
            if (held.signum() <= 0) {
                throw new OrderRejectedException("Dieses Wertpapier liegt nicht im Übungskonto. Verkaufen kann man nur, was man vorher gekauft hat.");
            }
            BigDecimal free = free(instrumentId, exceptOrder);
            if (terms.quantity().compareTo(free) > 0) {
                throw new OrderRejectedException(terms.quantity().compareTo(held) > 0
                        ? "Im Übungskonto liegen davon nur " + PracticeText.pieces(held) + "."
                        : "Von " + PracticeText.pieces(held) + " sind nur noch " + PracticeText.pieces(free.max(BigDecimal.ZERO))
                                + " frei, der Rest steckt in offenen Verkaufsorders. Streiche sie zuerst.");
            }
            return;
        }
        BigDecimal price = conditions.purchasePrice(market);
        if (price == null) return;
        Optional<Charge> charge = most(terms, instrument, price, market, now, pricing);
        if (charge.isEmpty()) return;
        BigDecimal needed = charge.get().value().add(charge.get().fee());
        BigDecimal available = available(pricing, exceptOrder);
        if (needed.compareTo(available) > 0) {
            throw new OrderRejectedException("Dafür reicht das Übungsgeld nicht: Nötig sind etwa " + PracticeText.euros(needed)
                    + ", frei sind " + PracticeText.euros(available) + ".");
        }
    }

    /**
     * Refuse a stop that the price has already passed. It would go off at once and at another price than the one entered:
     * whoever takes a stop for a target would sell now instead of later.
     */
    private static void ahead(PracticeOrder.Terms terms, BigDecimal market) {
        if (terms.stop() == null || market == null) return;
        boolean buy = terms.side() == OrderDraft.Side.BUY;
        int above = terms.stop().compareTo(market);
        if (buy ? above > 0 : above < 0) return;
        throw new OrderRejectedException("Der Stopp muss " + (buy ? "über" : "unter") + " dem Kurs von " + PracticeText.price(market) + " liegen, sonst wird sofort "
                + (buy ? "gekauft." : "verkauft."));
    }

    /** End of an order's validity at its venue; {@code null} when it stays until cancelled. */
    static Instant expiry(PracticeOrder.Terms terms, Instant from, TradingCalendar calendar) {
        LocalDate today = calendar.dayOf(from);
        return switch (terms.validity()) {
            case GOOD_TILL_CANCELLED -> null;
            case GOOD_TILL_DATE -> calendar.sessionEnd(terms.validUntil());
            case GOOD_FOR_DAY -> calendar.sessionEnd(sessionDay(today, from, calendar));
            case END_OF_MONTH -> {
                LocalDate first = sessionDay(today, from, calendar);
                LocalDate last = first.withDayOfMonth(first.lengthOfMonth());
                while (!calendar.tradingDay(last)) last = last.minusDays(1);
                yield calendar.sessionEnd(last);
            }
        };
    }

    /** The day whose session an order placed now takes part in: today, or the next trading day after the close. */
    private static LocalDate sessionDay(LocalDate today, Instant from, TradingCalendar calendar) {
        boolean stillOpen = calendar.tradingDay(today) && from.isBefore(calendar.sessionEnd(today));
        return stillOpen ? today : calendar.plusTradingDays(today.plusDays(1), 0);
    }

    // ── What the market does ────────────────────────────────────

    void put(PracticeOrder order) {
        orders.put(order.id(), order);
    }

    void put(PracticeInstrument instrument) {
        instruments.put(instrument.instrument().id(), instrument);
    }

    /**
     * Book an execution, or refuse the order when money or pieces no longer cover it.
     *
     * @param quantity pieces executed; less than ordered only for an immediate order, whose rest then expires
     */
    List<PracticeEvent> execute(PracticeOrder order, BigDecimal quantity, BigDecimal price, Instant time, boolean caughtUp, String note,
                                Pricing pricing) {
        PracticeInstrument instrument = instruments.get(instrumentOf(order)).at(order.terms().listing());
        Optional<Charge> priced = charge(order.terms().pieces(quantity), instrument, price, time, pricing);
        if (priced.isEmpty()) {
            // As if nobody had looked yet: the price that was found is found again once the rate is there.
            put(orders.get(order.id()).waitingFor("Wartet auf den Wechselkurs für " + instrument.currency() + "."));
            return List.of();
        }
        Charge charge = priced.get();
        boolean buy = order.terms().side() == OrderDraft.Side.BUY;
        if (buy && charge.value().add(charge.fee()).compareTo(ledger.cash()) > 0) {
            return refuse(order, time, "Das Übungsgeld reicht nicht mehr: Nötig wären "
                    + PracticeText.euros(charge.value().add(charge.fee())) + ", da sind " + PracticeText.euros(ledger.cash()) + ".");
        }
        if (!buy && held(instrumentOf(order)).compareTo(quantity) < 0) {
            return refuse(order, time, "Die Stücke sind nicht mehr im Übungskonto.");
        }
        PracticeBooking booking = new PracticeBooking(nextId(), buy ? PracticeBooking.Kind.BUY : PracticeBooking.Kind.SELL, time,
                instrumentOf(order), order.id(), quantity, price, instrument.currency(), charge.perEuro(),
                buy ? charge.value().add(charge.fee()).negate() : charge.value().subtract(charge.fee()), charge.fee(), charge.assumed(),
                caughtUp, note);
        book(booking);
        // A position lives at the venue of its last purchase; a sale elsewhere leaves it there.
        if (buy) put(instrument.price() == null ? instrument.priced(new PracticeInstrument.Price(price, price, time, charge.perEuro())) : instrument);
        State next = quantity.compareTo(order.terms().quantity()) < 0 ? State.EXPIRED_IMMEDIATE : State.FILLED;
        PracticeOrder done = order.filled(new PracticeOrder.Fill(booking.id(), quantity, price, time), next);
        put(done);
        List<PracticeEvent> events = new ArrayList<>();
        events.add(event(PracticeEvent.Kind.EXECUTED, done, booking));
        events.addAll(wakeFollowUps(done, quantity, time, pricing));
        return events;
    }

    /** End an order without an execution. */
    List<PracticeEvent> expire(PracticeOrder order, State state, Instant at, String reason) {
        PracticeOrder ended = order.waitingFor(reason).with(state, at);
        put(ended);
        dropFollowUps(ended, at, "Die Order davor ist abgelaufen.");
        return List.of(event(PracticeEvent.Kind.EXPIRED, ended, null));
    }

    private List<PracticeEvent> refuse(PracticeOrder order, Instant at, String reason) {
        PracticeOrder refused = order.waitingFor(reason).with(State.REJECTED, at);
        put(refused);
        dropFollowUps(refused, at, "Die Order davor wurde nicht ausgeführt.");
        return List.of(event(PracticeEvent.Kind.REFUSED, refused, null));
    }

    /** @param executed pieces the order before was executed with, which can be fewer than ordered */
    private List<PracticeEvent> wakeFollowUps(PracticeOrder parent, BigDecimal executed, Instant at, Pricing pricing) {
        List<PracticeEvent> events = new ArrayList<>();
        for (PracticeOrder sleeping : followUps(parent)) {
            PracticeOrder dormant = overWhatIsThere(sleeping, parent, executed, at);
            PracticeOrder.Terms terms = dormant.terms();
            Instant expires = terms.validity() == OrderDraft.Validity.GOOD_TILL_DATE && !pricing.calendar(terms.listing().exchangeId())
                    .sessionEnd(terms.validUntil()).isAfter(at) ? at : expiry(terms, at, pricing.calendar(terms.listing().exchangeId()));
            PracticeOrder awake = dormant.awake(at, expires);
            put(awake);
            try {
                cover(terms, awake.conditions(), instruments.get(instrumentOf(awake)).at(terms.listing()), null, at, pricing, awake.id());
            } catch (OrderRejectedException uncovered) {
                events.addAll(refuse(awake, at, uncovered.getMessage()));
            }
        }
        return events;
    }

    /** A stop over more pieces than there are would be refused and leave those that are there without any. */
    private PracticeOrder overWhatIsThere(PracticeOrder sleeping, PracticeOrder parent, BigDecimal executed, Instant at) {
        BigDecimal ordered = sleeping.terms().quantity();
        BigDecimal pieces = same(ordered, parent.terms().quantity()) ? executed : ordered;
        BigDecimal free = sleeping.terms().side() == OrderDraft.Side.SELL ? free(instrumentOf(sleeping), "") : pieces;
        if (free.signum() > 0) pieces = pieces.min(free);
        return same(pieces, ordered) ? sleeping : sleeping.pieces(pieces, at);
    }

    private void dropFollowUps(PracticeOrder parent, Instant at, String reason) {
        for (PracticeOrder dormant : followUps(parent)) put(dormant.waitingFor(reason).with(State.CANCELLED, at));
    }

    private List<PracticeOrder> followUps(PracticeOrder parent) {
        return orders.values().stream().filter(order -> order.state() == State.DORMANT && order.parentId().equals(parent.id())).toList();
    }

    /** Pieces that were in the account at a moment. */
    BigDecimal heldAt(String instrumentId, Instant moment) {
        BigDecimal held = BigDecimal.ZERO;
        for (PracticeBooking booking : bookings) {
            if (!booking.instrumentId().equals(instrumentId) || !booking.time().isBefore(moment)) continue;
            if (booking.kind() == PracticeBooking.Kind.BUY) held = held.add(booking.quantity());
            if (booking.kind().removesPieces()) held = held.subtract(booking.quantity());
        }
        return held;
    }

    /** What was in the account at the end of a day or came into it later: the securities whose prices tell its value since. */
    List<PracticeInstrument> heldSince(LocalDate day, ZoneId zone) {
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        Map<String, BigDecimal> held = new LinkedHashMap<>();
        for (PracticeBooking booking : bookings) {
            boolean bought = booking.kind() == PracticeBooking.Kind.BUY;
            if (!bought && (!booking.kind().removesPieces() || !booking.time().isBefore(end))) continue;
            held.merge(booking.instrumentId(), bought ? booking.quantity() : booking.quantity().negate(), BigDecimal::add);
        }
        return held.entrySet().stream().filter(entry -> entry.getValue().signum() > 0).flatMap(entry -> instrument(entry.getKey()).stream()).toList();
    }

    boolean dividendBooked(String instrumentId, LocalDate exDay, ZoneId zone) {
        return bookings.stream().anyMatch(booking -> booking.kind() == PracticeBooking.Kind.DIVIDEND
                && booking.instrumentId().equals(instrumentId) && LocalDate.ofInstant(booking.time(), zone).equals(exDay));
    }

    /** A dividend for the pieces held; nothing when there are none. */
    Optional<PracticeEvent> dividend(PracticeInstrument instrument, BigDecimal pieces, PracticeMarket.Dividend dividend, Instant at, Pricing pricing) {
        String currency = dividend.currency().isBlank() ? instrument.currency() : dividend.currency();
        BigDecimal perEuro = currency.equals("EUR") ? BigDecimal.ONE : pricing.perEuro(currency, at).orElse(null);
        if (perEuro == null || pieces.signum() <= 0) return Optional.empty();
        PracticeBooking booking = new PracticeBooking(nextId(), PracticeBooking.Kind.DIVIDEND, at, instrument.instrument().id(), "", pieces,
                dividend.amount(), currency, perEuro, euros(pieces.multiply(dividend.amount()), perEuro), null, false, false,
                "Vor Steuern, gebucht am Ex-Tag.");
        book(booking);
        return Optional.of(new PracticeEvent(id, PracticeEvent.Kind.DIVIDEND, instrument.instrument(), Optional.empty(), Optional.of(booking)));
    }

    /**
     * The end of a product: every piece leaves the account for what it pays, and its open orders are dropped.
     *
     * @param payout amount per piece in euros; zero after a knock-out without a residual value
     */
    List<PracticeEvent> end(PracticeInstrument instrument, PracticeBooking.Kind kind, BigDecimal payout, Instant at, String note) {
        String instrumentId = instrument.instrument().id();
        for (PracticeOrder order : orders()) {
            if (order.open() && instrumentOf(order).equals(instrumentId)) {
                put(order.waitingFor("Das Produkt ist beendet.").with(State.CANCELLED, at));
            }
        }
        BigDecimal pieces = held(instrumentId);
        if (pieces.signum() <= 0) return List.of();
        PracticeBooking booking = new PracticeBooking(nextId(), kind, at, instrumentId, "", pieces, payout, "EUR", BigDecimal.ONE,
                pieces.multiply(payout).setScale(2, RoundingMode.HALF_UP), null, false, false, note);
        book(booking);
        return List.of(new PracticeEvent(id, PracticeEvent.Kind.PRODUCT_ENDED, instrument.instrument(), Optional.empty(), Optional.of(booking)));
    }

    private void book(PracticeBooking booking) {
        ledger.add(booking);
        bookings.add(booking);
    }

    private PracticeEvent event(PracticeEvent.Kind kind, PracticeOrder order, PracticeBooking booking) {
        return new PracticeEvent(id, kind, instruments.get(instrumentOf(order)).instrument(), Optional.of(order), Optional.ofNullable(booking));
    }

    private String nextId() {
        return PracticeAccounts.numberOf(id) + "-" + ++lastNumber;
    }

    // ── Value ───────────────────────────────────────────────────

    /** The open positions with the prices at which open sales would end them. */
    List<PracticePosition> positions(Pricing pricing) {
        List<PracticePosition> positions = new ArrayList<>();
        for (PracticeLedger.Holding holding : ledger.holdings().values()) {
            PracticeInstrument instrument = instruments.get(holding.instrumentId());
            if (instrument == null) continue;
            BigDecimal stop = null;
            BigDecimal target = null;
            for (PracticeOrder order : workingOrders()) {
                if (order.terms().side() != OrderDraft.Side.SELL || !instrumentOf(order).equals(holding.instrumentId())) continue;
                BigDecimal level = order.terms().type() == OrderDraft.Type.TRAILING_STOP ? order.trailingStop() : order.terms().stop();
                BigDecimal limit = order.terms().type() == OrderDraft.Type.STOP_LIMIT ? null : order.terms().limit();
                if (level != null) stop = stop == null ? level : stop.max(level);
                if (limit != null) target = target == null ? limit : target.min(limit);
            }
            BigDecimal value = value(holding, pricing);
            BigDecimal result = value.subtract(holding.cost()).setScale(2, RoundingMode.HALF_UP);
            BigDecimal units = holding.quantity().multiply(instrument.factor());
            positions.add(new PracticePosition(id, name, !owner.isEmpty(), instrument.instrument(), instrument.listing(), holding.quantity(),
                    holding.cost().divide(units, MathContext.DECIMAL64), entry(holding, instrument.currency()), instrument.price() == null ? null : instrument.price().bid(),
                    instrument.price() == null ? null : instrument.price().time(), value, result, percent(result, holding.cost()), stop, target,
                    originOf(holding.instrumentId()), holding.since()));
        }
        return positions;
    }

    /** What the open pieces were bought at on average, in this currency; null when some were bought in another one. */
    private BigDecimal entry(PracticeLedger.Holding holding, String currency) {
        BigDecimal sum = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> lot : ledger.openPieces(holding.instrumentId()).entrySet()) {
            PracticeBooking bought = bookings.stream().filter(line -> line.id().equals(lot.getKey())).findFirst().orElseThrow();
            if (bought.price() == null || !bought.currency().equals(currency)) return null;
            sum = sum.add(bought.price().multiply(lot.getValue()));
        }
        return sum.divide(holding.quantity(), 4, RoundingMode.HALF_UP);
    }

    /** Where the idea for the latest purchase came from. */
    private String originOf(String instrumentId) {
        for (int i = bookings.size() - 1; i >= 0; i--) {
            PracticeBooking booking = bookings.get(i);
            if (booking.kind() != PracticeBooking.Kind.BUY || !booking.instrumentId().equals(instrumentId)) continue;
            String origin = order(booking.orderId()).map(PracticeOrder::origin).orElse("");
            if (!origin.isEmpty()) return origin;
        }
        return "";
    }

    /** What a sale of the open pieces would bring at the last known bid, before its fee, in euros. */
    BigDecimal value(PracticeLedger.Holding holding, Pricing pricing) {
        PracticeInstrument instrument = instruments.get(holding.instrumentId());
        PracticeInstrument.Price price = instrument == null ? null : instrument.price();
        if (price == null) return holding.cost();
        BigDecimal perEuro = instrument.currency().equals("EUR") ? BigDecimal.ONE
                : pricing.perEuro(instrument.currency()).orElse(price.perEuro());
        if (perEuro == null || perEuro.signum() <= 0) return holding.cost();
        return euros(holding.quantity().multiply(price.bid()).multiply(instrument.factor()), perEuro);
    }

    BigDecimal positionsValue(Pricing pricing) {
        return ledger.holdings().values().stream().map(holding -> value(holding, pricing)).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    List<PracticeDay> days() {
        return days.entrySet().stream().map(entry -> new PracticeDay(entry.getKey(), entry.getValue())).toList();
    }

    /** Remember what the account is worth on a day; the last value of a day stays. */
    boolean day(LocalDate day, BigDecimal value) {
        BigDecimal before = days.put(day, value);
        return before == null || before.compareTo(value) != 0;
    }

    PracticeReport report(LocalDate today, Pricing pricing) {
        BigDecimal positions = positionsValue(pricing);
        BigDecimal total = ledger.cash().add(positions);
        BigDecimal result = total.subtract(startCapital);
        Map.Entry<LocalDate, BigDecimal> previous = days.lowerEntry(today);
        BigDecimal yesterday = previous == null ? startCapital : previous.getValue();
        BigDecimal todayResult = total.subtract(yesterday);
        Instant oldest = ledger.holdings().keySet().stream().map(instruments::get)
                .filter(entry -> entry != null && entry.price() != null && entry.price().time() != null)
                .map(entry -> entry.price().time()).min(Comparator.naturalOrder()).orElse(null);
        TreeMap<LocalDate, BigDecimal> history = new TreeMap<>(days);
        history.put(today, total);
        return new PracticeReport(id, name, opened, startCapital, ledger.cash(), reserved(pricing, "").min(ledger.cash()), positions, total,
                result.subtract(ledger.realised()), ledger.realised(), result, percent(result, startCapital), todayResult,
                percent(todayResult, yesterday), ledger.fees(), ledger.dividends(), oldest,
                history.entrySet().stream().map(entry -> new PracticeDay(entry.getKey(), entry.getValue())).toList());
    }

    /** Value at the end of a day in the past from the books and that day's closing prices; empty when a price is missing. */
    Optional<BigDecimal> valueAt(LocalDate day, ZoneId zone, java.util.function.BiFunction<PracticeInstrument, LocalDate, Optional<BigDecimal>> close,
                                 Pricing pricing) {
        Instant end = day.plusDays(1).atStartOfDay(zone).toInstant();
        PracticeLedger then = new PracticeLedger();
        for (PracticeBooking booking : bookings.stream().filter(entry -> entry.time().isBefore(end))
                .sorted(Comparator.comparing(PracticeBooking::time)).toList()) {
            try {
                then.add(booking);
            } catch (RuntimeException outOfOrder) {
                return Optional.empty();
            }
        }
        BigDecimal sum = then.cash();
        for (PracticeLedger.Holding holding : then.holdings().values()) {
            PracticeInstrument instrument = instruments.get(holding.instrumentId());
            Optional<BigDecimal> price = instrument == null ? Optional.empty() : close.apply(instrument, day);
            BigDecimal perEuro = instrument == null ? null : instrument.currency().equals("EUR") ? BigDecimal.ONE
                    : pricing.perEuro(instrument.currency(), end.minusSeconds(1)).orElse(null);
            if (price.isEmpty() || perEuro == null) return Optional.empty();
            sum = sum.add(euros(holding.quantity().multiply(price.get()).multiply(instrument.factor()), perEuro));
        }
        return Optional.of(sum);
    }

    private static BigDecimal percent(BigDecimal part, BigDecimal whole) {
        return whole.signum() == 0 ? BigDecimal.ZERO : part.movePointRight(2).divide(whole, 2, RoundingMode.HALF_UP);
    }

    // ── The account itself ──────────────────────────────────────

    void rename(String value) {
        if (value != null && !value.isBlank()) name = value.strip();
    }

    void fees(PracticeFees value) {
        fees = value;
    }
}
