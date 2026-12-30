package com.aresstack.aitrader.domain.practice;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One line of a practice account's books. The account has no other memory of money and pieces:
 * cash, holdings and results are always added up from these lines ({@link PracticeLedger}).
 *
 * @param instrumentId the instrument; empty for a line without one
 * @param orderId      the order that led to it; empty when none did
 * @param quantity     pieces moved, always positive; zero for a line that moves no pieces
 * @param price        price per piece in {@code currency}; {@code null} without one
 * @param currency     currency of the price
 * @param perEuro      units of {@code currency} per euro used for the conversion; 1 for euros
 * @param cash         change of the cash balance in euros, the fee included; negative for a purchase
 * @param fee          fee in euros contained in {@code cash}; never negative
 * @param feeAssumed   whether the fee is the account's assumption instead of a tariff's figure
 * @param caughtUp     whether the execution was found afterwards in the candles
 * @param note         remark for the user in German; empty when there is nothing to say
 */
public record PracticeBooking(String id, Kind kind, Instant time, String instrumentId, String orderId, BigDecimal quantity,
                              BigDecimal price, String currency, BigDecimal perEuro, BigDecimal cash, BigDecimal fee,
                              boolean feeAssumed, boolean caughtUp, String note) {
    public enum Kind {
        START("Startguthaben"),
        BUY("Kauf"),
        SELL("Verkauf"),
        DIVIDEND("Dividende"),
        /** A product reached its last day and paid out. */
        EXPIRY("Fälligkeit"),
        /** The underlying touched the barrier; the product ended. */
        KNOCK_OUT("Knock-out");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        /** Whether the line takes pieces out of the holdings. */
        public boolean removesPieces() {
            return this == SELL || this == EXPIRY || this == KNOCK_OUT;
        }
    }

    public PracticeBooking {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(cash, "cash");
        instrumentId = instrumentId == null ? "" : instrumentId;
        orderId = orderId == null ? "" : orderId;
        quantity = quantity == null ? BigDecimal.ZERO : quantity;
        currency = currency == null || currency.isBlank() ? "EUR" : currency;
        perEuro = perEuro == null ? BigDecimal.ONE : perEuro;
        fee = fee == null ? BigDecimal.ZERO : fee;
        note = note == null ? "" : note;
    }

    /** The money a practice account starts with. */
    public static PracticeBooking start(String id, Instant time, BigDecimal amount) {
        return new PracticeBooking(id, Kind.START, time, "", "", null, null, "EUR", null, amount, null, false, false, "");
    }
}
