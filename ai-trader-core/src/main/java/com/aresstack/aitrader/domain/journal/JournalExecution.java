package com.aresstack.aitrader.domain.journal;

import com.aresstack.aitrader.domain.trading.InstrumentRef;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * One purchase or one end of pieces, no matter where the journal learnt of it.
 *
 * @param book       the account it belongs to; accounts are never mixed
 * @param timeKnown  whether {@code time} is the moment of the execution or only its day
 * @param price      price per piece in {@code currency}; {@code null} when none is known
 * @param euros      value of the pieces in euros without fees; {@code null} while an exchange rate is missing
 * @param fee        fee in euros; {@code null} when nobody states one
 * @param origin     what the order was said to come from, e.g. "Idee: Rücksetzer"; may be empty
 * @param stop       stop planned with a purchase; {@code null} without one
 * @param target     target planned with a purchase; {@code null} without one
 */
public record JournalExecution(String id, String book, InstrumentRef instrument, JournalProduct product, Kind kind, Instant time,
                               boolean timeKnown, BigDecimal quantity, BigDecimal price, String currency, BigDecimal euros,
                               BigDecimal fee, String origin, BigDecimal stop, BigDecimal target) {
    public enum Kind {
        BUY("Kauf"), SALE("Verkauf"),
        /** The pieces were sold by the stop. */
        STOP("Verkauf durch den Stopp"),
        /** The pieces were sold at the planned target. */
        TARGET("Verkauf am Ziel"),
        EXPIRY("Fälligkeit"), KNOCK_OUT("Knock-out");

        private final String label;

        Kind(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    public JournalExecution {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(book, "book");
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(quantity, "quantity");
        product = product == null ? JournalProduct.OTHER : product;
        currency = currency == null || currency.isBlank() ? "EUR" : currency;
        origin = origin == null ? "" : origin.strip();
    }

    public boolean purchase() {
        return kind == Kind.BUY;
    }
}
