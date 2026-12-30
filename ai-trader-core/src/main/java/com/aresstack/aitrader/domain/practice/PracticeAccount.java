package com.aresstack.aitrader.domain.practice;

import com.aresstack.aitrader.domain.AccountId;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * A practice account with everything it has to remember, as it is written to disk.
 *
 * @param owner       who trades in it when it is not the user, e.g. an advisor's name; empty for the user's own
 * @param opened      when it was opened or last started over
 * @param instruments by instrument id
 * @param days        the account value per day, oldest first
 * @param lastNumber  last running number given to an order or a booking
 */
public record PracticeAccount(String id, String name, String owner, Instant opened, BigDecimal startCapital, PracticeFees fees,
                              List<PracticeBooking> bookings, List<PracticeOrder> orders,
                              Map<String, PracticeInstrument> instruments, List<PracticeDay> days, int lastNumber) {
    /** What an account is called until the user gives it a name of its own. */
    public static final String USUAL_NAME = "Übungskonto";
    /** The play money suggested for a new account. */
    public static final BigDecimal USUAL_CAPITAL = new BigDecimal("10000.00");

    public PracticeAccount {
        Objects.requireNonNull(id, "id");
        if (!PracticeAccounts.isPractice(id)) throw new IllegalArgumentException("Not the id of a practice account.");
        name = name == null || name.isBlank() ? USUAL_NAME : name.strip();
        owner = owner == null ? "" : owner.strip();
        Objects.requireNonNull(opened, "opened");
        if (startCapital == null || startCapital.signum() <= 0) throw new IllegalArgumentException("The start capital must be positive.");
        fees = fees == null ? PracticeFees.USUAL : fees;
        bookings = bookings == null ? List.of() : List.copyOf(bookings);
        orders = orders == null ? List.of() : List.copyOf(orders);
        instruments = instruments == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(instruments));
        days = days == null ? List.of() : List.copyOf(days);
    }

    /**
     * A new account that holds nothing but its play money.
     *
     * @param number running number of its first booking; higher than 1 when it follows an earlier account of the same id
     */
    public static PracticeAccount open(AccountId id, String name, String owner, BigDecimal startCapital, PracticeFees fees, Instant now,
                                       int number) {
        String first = PracticeAccounts.numberOf(id) + "-" + number;
        return new PracticeAccount(id.value(), name, owner, now, startCapital, fees,
                List.of(PracticeBooking.start(first, now, startCapital)), List.of(), Map.of(), List.of(), number);
    }

    /** Whether somebody else trades in it, so the user only looks on. */
    public boolean model() {
        return !owner.isEmpty();
    }

    public AccountId accountId() {
        return new AccountId(id);
    }
}
