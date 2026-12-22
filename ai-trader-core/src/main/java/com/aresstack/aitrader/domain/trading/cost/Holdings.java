package com.aresstack.aitrader.domain.trading.cost;

import com.aresstack.aitrader.domain.AccountId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * The pieces of one instrument in one account: reconciled total, pieces reserved by working sell
 * orders and free pieces. Free pieces exist only for a reconciled state; with stale, missing or
 * contradictory data nothing is reported as free and nothing is invented.
 *
 * @param total    reconciled position; {@code null} unless reconciled or stale
 * @param reserved remaining quantities of working sell orders; {@code null} when unknown
 * @param asOf     time of the account snapshot the figures come from
 * @param note     for a conflict: what contradicts, so the user can check at the broker directly
 */
public record Holdings(AccountId account, String instrumentId, Status status, BigDecimal total, BigDecimal reserved,
                       Instant asOf, String note) {
    public enum Status {
        /** Position and orders come from one current account snapshot. */
        RECONCILED,
        /** The last known figures; the connection or the order stream is interrupted. */
        STALE,
        /** No account data: not the same as an empty position. */
        UNAVAILABLE,
        /** Position and order data contradict each other; reload before planning a sale. */
        CONFLICT
    }

    public Holdings {
        Objects.requireNonNull(status, "status");
        instrumentId = instrumentId == null ? "" : instrumentId;
        note = note == null ? "" : note;
        if (status == Status.RECONCILED && (total == null || reserved == null)) {
            throw new IllegalArgumentException("Reconciled holdings need total and reserved quantities.");
        }
    }

    public static Holdings unavailable(AccountId account, String instrumentId, String reason) {
        return new Holdings(account, instrumentId, Status.UNAVAILABLE, null, null, null, reason);
    }

    /** Pieces a new sell draft may use; empty unless the state is reconciled. */
    public Optional<BigDecimal> free() {
        if (status != Status.RECONCILED) return Optional.empty();
        BigDecimal free = total.subtract(reserved);
        return Optional.of(free.signum() < 0 ? BigDecimal.ZERO : free);
    }

    /** A real empty position, as opposed to an unknown one. */
    public boolean confirmedFlat() {
        return status == Status.RECONCILED && total.signum() == 0;
    }
}
