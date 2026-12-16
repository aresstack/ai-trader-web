package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public final class OrderExecution {
    private final BigDecimal quantity;
    private final BigDecimal price;
    private final Instant time;
    private final ExecutionBookingStatus bookingStatus;

    public OrderExecution(BigDecimal quantity, BigDecimal price, Instant time,
                          ExecutionBookingStatus bookingStatus) {
        this.quantity = Objects.requireNonNull(quantity, "quantity");
        this.price = Objects.requireNonNull(price, "price");
        this.time = time;
        this.bookingStatus = Objects.requireNonNull(bookingStatus, "bookingStatus");
    }
    public BigDecimal quantity() { return quantity; }
    public BigDecimal price() { return price; }
    public Instant time() { return time; }
    public ExecutionBookingStatus bookingStatus() { return bookingStatus; }
}
