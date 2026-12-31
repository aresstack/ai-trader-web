package com.aresstack.aitrader.application.trading.position;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.practice.PracticeAccount;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * A position of the user as its account reports it, in the depot of the bank or in one of their own practice accounts.
 *
 * @param practice the practice account it lies in; {@code null} for the depot of the bank
 * @param account  what the user calls that account; empty for the depot of the bank
 * @param listing  venue its price comes from; {@code null} when none is known
 * @param quantity pieces held, more than zero
 * @param free     pieces no waiting order holds; {@code null} when nobody can tell
 * @param cost     what one piece cost on average, in {@code currency}; {@code null} when unknown
 * @param currency currency of cost, value and result
 * @param entry    what one piece cost at its venue, in the currency of the listing; {@code null} when unknown
 * @param price    what one piece brings now, in the currency of the listing; {@code null} when unknown
 * @param value    what all pieces bring now; {@code null} when unknown
 * @param result   what has been won or lost with them; {@code null} when unknown
 * @param percent  the same in percent of their cost; {@code null} when unknown
 * @param stop     price at which a waiting order limits the loss, in the currency of the listing; {@code null} without one
 * @param target   price at which a waiting order takes the gain, in the currency of the listing; {@code null} without one
 * @param since    when it was bought; {@code null} when unknown
 */
public record OwnPosition(AccountId practice, String account, Instrument instrument, Listing listing, BigDecimal quantity, BigDecimal free,
                          BigDecimal cost, String currency, BigDecimal entry, BigDecimal price, BigDecimal value, BigDecimal result, Double percent,
                          BigDecimal stop, BigDecimal target, Instant since) {
    public OwnPosition {
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(quantity, "quantity");
        if (quantity.signum() <= 0) throw new IllegalArgumentException("A position has at least one piece.");
        account = account == null ? "" : account.strip();
        currency = currency == null ? "" : currency.strip();
    }

    /** Tells it from every other position of the user. */
    public String key() {
        return key(practice, instrument.id());
    }

    /** The key of what is held of a security in a practice account; {@code null} for the depot of the bank. */
    public static String key(AccountId practice, String instrumentId) {
        return (practice == null ? "depot" : practice.value()) + ":" + instrumentId;
    }

    /** Whether it is held with play money. */
    public boolean practising() {
        return practice != null;
    }

    /** What the user calls the place it lies in: "Depot", "Übungskonto" or the name of the practice account. */
    public String place() {
        return !practising() ? "Depot" : account.isEmpty() ? PracticeAccount.USUAL_NAME : account;
    }

    /** The same within a sentence: "im Depot", "im Übungskonto 2", "im Übungskonto „Scheine“". */
    public String where() {
        return !practising() || place().startsWith(PracticeAccount.USUAL_NAME) ? "im " + place() : "im " + PracticeAccount.USUAL_NAME + " „" + place() + "“";
    }

    /** Pieces that can be sold now; all of them while nobody can tell. */
    public BigDecimal sellable() {
        return free == null ? quantity : free;
    }
}
