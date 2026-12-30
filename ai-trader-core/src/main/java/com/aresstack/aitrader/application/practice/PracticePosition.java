package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.math.BigDecimal;
import java.time.Instant;

/**
 * One open position of a practice account.
 *
 * @param model         whether the account is somebody else's model account
 * @param listing       the venue whose bid values the position
 * @param averageCost   cost per piece in euros, purchase fees included
 * @param entry         average purchase price of the pieces still held in the listing's currency, without fees;
 *                      {@code null} when some were bought in another currency
 * @param bid           last known bid in the listing's currency; {@code null} when none is known
 * @param bidTime       time of that bid; {@code null} when unknown
 * @param value         what a sale would bring now in euros, before its fee
 * @param result        {@code value} minus the cost, in euros
 * @param resultPercent the same as a share of the cost
 * @param stop          price at which an open sell order limits the loss, in the listing's currency; {@code null} without one
 * @param target        price at which an open sell order takes the profit; {@code null} without one
 * @param origin        where the idea came from; empty when nothing was said
 * @param since         first purchase of the pieces still held
 */
public record PracticePosition(AccountId account, String accountName, boolean model, Instrument instrument, Listing listing,
                               BigDecimal quantity, BigDecimal averageCost, BigDecimal entry, BigDecimal bid, Instant bidTime, BigDecimal value,
                               BigDecimal result, BigDecimal resultPercent, BigDecimal stop, BigDecimal target, String origin,
                               Instant since) {
}
