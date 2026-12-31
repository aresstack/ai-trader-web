package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.trading.FifoLots;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * What the lines of a practice account add up to: cash, open pieces with their cost, and the
 * result of everything that was closed. The oldest pieces are sold first, purchase fees belong to
 * the cost, so every result is after fees.
 */
public final class PracticeLedger {
    /** Open pieces of one instrument with their cost in euros, fees included. */
    public record Holding(String instrumentId, BigDecimal quantity, BigDecimal cost, Instant since) {
    }

    private final Map<String, FifoLots> lots = new LinkedHashMap<>();
    private final Map<String, BigDecimal> results = new LinkedHashMap<>();
    private BigDecimal cash = BigDecimal.ZERO;
    private BigDecimal deposits = BigDecimal.ZERO;
    private BigDecimal realised = BigDecimal.ZERO;
    private BigDecimal fees = BigDecimal.ZERO;
    private BigDecimal dividends = BigDecimal.ZERO;

    public static PracticeLedger of(Collection<PracticeBooking> bookings) {
        PracticeLedger ledger = new PracticeLedger();
        bookings.forEach(ledger::add);
        return ledger;
    }

    /**
     * Take one more line into the sums.
     *
     * @throws FifoLots.InsufficientLotsException when a line takes out more pieces than are there; nothing changes then
     */
    public void add(PracticeBooking booking) {
        switch (booking.kind()) {
            case START -> deposits = deposits.add(booking.cash());
            case BUY -> lots.computeIfAbsent(booking.instrumentId(), key -> new FifoLots())
                    .buy(booking.id(), booking.time(), booking.quantity(), booking.cash().negate());
            case DIVIDEND -> {
                dividends = dividends.add(booking.cash());
                close(booking, booking.cash());
            }
            case SELL, EXPIRY, KNOCK_OUT -> {
                FifoLots held = lots.getOrDefault(booking.instrumentId(), new FifoLots());
                BigDecimal basis = held.sell(booking.id(), booking.quantity()).costBasis();
                if (held.isEmpty()) lots.remove(booking.instrumentId());
                close(booking, booking.cash().subtract(basis).setScale(2, RoundingMode.HALF_UP));
            }
        }
        cash = cash.add(booking.cash());
        fees = fees.add(booking.fee());
    }

    private void close(PracticeBooking booking, BigDecimal result) {
        realised = realised.add(result);
        results.put(booking.id(), result);
    }

    public BigDecimal cash() {
        return cash;
    }

    /** Money paid in: the start capital. */
    public BigDecimal deposits() {
        return deposits;
    }

    /** Result of all sales, expiries, knock-outs and dividends, after fees. */
    public BigDecimal realised() {
        return realised;
    }

    public BigDecimal fees() {
        return fees;
    }

    public BigDecimal dividends() {
        return dividends;
    }

    /** The realised result of one line; {@code null} for a line that closed nothing. */
    public BigDecimal resultOf(String bookingId) {
        return results.get(bookingId);
    }

    public BigDecimal quantity(String instrumentId) {
        FifoLots held = lots.get(instrumentId);
        return held == null ? BigDecimal.ZERO : held.openQuantity();
    }

    /** What the pieces sold next have cost, the oldest first and fees included; {@code null} when there are not as many. */
    public BigDecimal costOfNext(String instrumentId, BigDecimal quantity) {
        FifoLots held = lots.get(instrumentId);
        if (held == null || quantity.signum() <= 0 || quantity.compareTo(held.openQuantity()) > 0) return null;
        FifoLots tried = new FifoLots();
        held.openLots().forEach(lot -> tried.buy(lot.reference(), lot.time(), lot.quantity(), lot.cost()));
        return tried.sell("", quantity).costBasis();
    }

    /** Pieces of an instrument that are still there, by the id of the purchase they came with. */
    public Map<String, BigDecimal> openPieces(String instrumentId) {
        Map<String, BigDecimal> pieces = new LinkedHashMap<>();
        FifoLots held = lots.get(instrumentId);
        if (held != null) held.openLots().forEach(lot -> pieces.merge(lot.reference(), lot.quantity(), BigDecimal::add));
        return pieces;
    }

    /** Open pieces per instrument, in the order they were first bought. */
    public Map<String, Holding> holdings() {
        Map<String, Holding> holdings = new LinkedHashMap<>();
        lots.forEach((instrument, held) -> holdings.put(instrument,
                new Holding(instrument, held.openQuantity(), held.openCost(), held.openLots().getFirst().time())));
        return Collections.unmodifiableMap(holdings);
    }
}
