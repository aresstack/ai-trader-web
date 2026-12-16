package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Objects;

public final class OrderDraft {
    public enum Side { BUY, SELL }
    public enum Type { MARKET, LIMIT, STOP, STOP_LIMIT }

    private final Listing listing;
    private final Side side;
    private final Type type;
    private final BigDecimal quantity;
    private final BigDecimal limit;
    private final BigDecimal stop;
    private final LocalDate validUntil;

    public OrderDraft(Listing listing, Side side, Type type, BigDecimal quantity,
                      BigDecimal limit, BigDecimal stop, LocalDate validUntil) {
        this.listing = Objects.requireNonNull(listing, "listing");
        this.side = Objects.requireNonNull(side, "side");
        this.type = Objects.requireNonNull(type, "type");
        this.quantity = positive(quantity, "quantity");
        this.limit = limit;
        this.stop = stop;
        this.validUntil = validUntil;
        if ((type == Type.LIMIT || type == Type.STOP_LIMIT) && this.limit == null) {
            throw new IllegalArgumentException("Limit price is required.");
        }
        if ((type == Type.STOP || type == Type.STOP_LIMIT) && this.stop == null) {
            throw new IllegalArgumentException("Stop price is required.");
        }
    }

    private static BigDecimal positive(BigDecimal value, String field) {
        if (value == null || value.signum() <= 0) throw new IllegalArgumentException(field + " must be positive.");
        return value;
    }

    public Listing listing() { return listing; }
    public Side side() { return side; }
    public Type type() { return type; }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal limit() { return limit; }
    public BigDecimal stop() { return stop; }
    public LocalDate validUntil() { return validUntil; }
}
