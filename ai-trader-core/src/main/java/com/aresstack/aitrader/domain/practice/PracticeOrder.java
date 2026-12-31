package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.TrailingOffset;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * One order of a practice account in the form it is stored. Immutable: every change gives a new
 * value, so a reader never sees half an update.
 *
 * @param requestId    id of the request that created it
 * @param parentId     the order whose execution wakes this one; empty for an order of its own
 * @param origin       where the idea came from, e.g. "Idee: Rücksetzer"; empty when nothing was said
 * @param since        from when prices count: the placing, the last change or the parent's execution
 * @param checkedUntil until when the market was watched for this order; the time after it is caught up from candles
 * @param expiresAt    end of its validity; {@code null} when it stays until cancelled
 * @param waitingFor   why it is not executed although it could be, in German; empty when nothing hinders it
 */
public record PracticeOrder(String id, String requestId, String parentId, String origin, Terms terms, State state, BigDecimal trailingStop,
                            boolean triggered, Instant created, Instant modified, Instant since, Instant checkedUntil,
                            Instant expiresAt, List<Fill> fills, String waitingFor) {
    public enum State {
        /** Sleeps until its parent order has been executed. */
        DORMANT,
        WORKING, FILLED, CANCELLED, EXPIRED,
        /** An immediate order that found no match. */
        EXPIRED_IMMEDIATE,
        REJECTED;

        public boolean open() {
            return this == DORMANT || this == WORKING;
        }
    }

    /** What the user ordered; the plain form of an {@link OrderDraft}. */
    public record Terms(Listing listing, OrderDraft.Side side, OrderDraft.Type type, BigDecimal quantity, BigDecimal limit,
                        BigDecimal stop, TrailingOffset trailingOffset, OrderDraft.Validity validity, LocalDate validUntil,
                        OrderDraft.Restriction restriction) {
        public Terms {
            Objects.requireNonNull(listing, "listing");
            Objects.requireNonNull(side, "side");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(quantity, "quantity");
            validity = validity == null ? OrderDraft.Validity.GOOD_FOR_DAY : validity;
            restriction = restriction == null ? OrderDraft.Restriction.NONE : restriction;
        }

        public static Terms of(OrderDraft draft) {
            return new Terms(draft.listing(), draft.side(), draft.type(), draft.quantity(), draft.limit(), draft.stop(),
                    draft.trailingOffset(), draft.validity(), draft.validUntil(), draft.restriction());
        }

        /** What the order waits for before it has seen a price. */
        public OrderConditions conditions() {
            return new OrderConditions(side, type, limit, stop, trailingOffset, null, false);
        }

        /** The same order over another number of pieces. */
        public Terms pieces(BigDecimal number) {
            return new Terms(listing, side, type, number, limit, stop, trailingOffset, validity, validUntil, restriction);
        }

        /** The same order as a draft; checks the combination again, e.g. after a change. */
        public OrderDraft draft() {
            return OrderDraft.builder(listing, side, type, quantity).limit(limit).stop(stop).trailingOffset(trailingOffset)
                    .validity(validity).validUntil(validUntil).restriction(restriction).build();
        }
    }

    /** One execution; the money is in the booking with the same id. */
    public record Fill(String bookingId, BigDecimal quantity, BigDecimal price, Instant time) {
    }

    public PracticeOrder {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(terms, "terms");
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(created, "created");
        requestId = requestId == null ? "" : requestId;
        parentId = parentId == null ? "" : parentId;
        origin = origin == null ? "" : origin.strip();
        modified = modified == null ? created : modified;
        since = since == null ? created : since;
        checkedUntil = checkedUntil == null ? since : checkedUntil;
        fills = fills == null ? List.of() : List.copyOf(fills);
        waitingFor = waitingFor == null ? "" : waitingFor;
    }

    public boolean open() {
        return state.open();
    }

    public boolean working() {
        return state == State.WORKING;
    }

    public OrderConditions conditions() {
        return new OrderConditions(terms.side(), terms.type(), terms.limit(), terms.stop(), terms.trailingOffset(), trailingStop, triggered);
    }

    public PracticeOrder with(OrderConditions reached) {
        return new PracticeOrder(id, requestId, parentId, origin, terms, state, reached.trailingStop(), reached.triggered(), created, modified,
                since, checkedUntil, expiresAt, fills, waitingFor);
    }

    public PracticeOrder with(State next, Instant at) {
        return new PracticeOrder(id, requestId, parentId, origin, terms, next, trailingStop, triggered, created, at, since, checkedUntil,
                expiresAt, fills, waitingFor);
    }

    /** The same order over fewer pieces, because others of them were sold in the meantime; what it has reached stays. */
    public PracticeOrder pieces(BigDecimal number, Instant at) {
        return new PracticeOrder(id, requestId, parentId, origin, terms.pieces(number), state, trailingStop, triggered, created, at, since,
                checkedUntil, expiresAt, fills, waitingFor);
    }

    public PracticeOrder checkedUntil(Instant until) {
        return new PracticeOrder(id, requestId, parentId, origin, terms, state, trailingStop, triggered, created, modified, since, until,
                expiresAt, fills, waitingFor);
    }

    public PracticeOrder waitingFor(String reason) {
        return new PracticeOrder(id, requestId, parentId, origin, terms, state, trailingStop, triggered, created, modified, since, checkedUntil,
                expiresAt, fills, reason);
    }

    public PracticeOrder filled(Fill fill, State next) {
        List<Fill> all = new java.util.ArrayList<>(fills);
        all.add(fill);
        return new PracticeOrder(id, requestId, parentId, origin, terms, next, trailingStop, triggered, created, fill.time(), since,
                checkedUntil, expiresAt, all, "");
    }

    /** Start watching the market for this order: a follow-up order whose parent was executed. */
    public PracticeOrder awake(Instant at, Instant expires) {
        return new PracticeOrder(id, requestId, parentId, origin, terms, State.WORKING, null, false, created, at, at, at, expires, fills, "");
    }

    /** The order with new terms; what it had reached starts over, and only prices from now on count. */
    public PracticeOrder changed(Terms next, Instant at, Instant expires) {
        return new PracticeOrder(id, requestId, parentId, origin, next, state, trailingStop, false, created, at, at, at, expires, fills, "");
    }
}
