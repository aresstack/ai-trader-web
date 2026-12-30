package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.practice.PracticeBooking;
import com.aresstack.aitrader.domain.practice.PracticeOrder;

import java.util.Optional;

/**
 * Something that happened in a practice account without the user doing it at that moment: an
 * execution, an expired or refused order, a dividend, the end of a product.
 *
 * @param order   the order concerned as it is now; empty for a dividend or the end of a product
 * @param booking the line it left in the books; empty when no money moved
 */
public record PracticeEvent(AccountId account, Kind kind, Instrument instrument, Optional<PracticeOrder> order,
                            Optional<PracticeBooking> booking) {
    public enum Kind { EXECUTED, EXPIRED, REFUSED, DIVIDEND, PRODUCT_ENDED }
}
