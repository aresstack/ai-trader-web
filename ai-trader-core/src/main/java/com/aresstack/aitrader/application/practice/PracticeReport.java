package com.aresstack.aitrader.application.practice;

import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.practice.PracticeDay;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

/**
 * How a practice account stands, all amounts in euros and after fees. Positions are valued at the
 * bid, the price a sale would bring now.
 *
 * @param reserved       money set aside for open purchases; part of {@code cash}
 * @param total          cash and positions
 * @param openResult     result of the open positions
 * @param realisedResult result of everything closed, dividends included
 * @param result         {@code total} minus the start capital
 * @param resultPercent  the same as a share of the start capital
 * @param todayResult    change since the end of the previous day
 * @param todayPercent   the same as a share of the value at the end of the previous day
 * @param pricesAsOf     time of the oldest price behind an open position; {@code null} without positions
 * @param days           the account value per day, oldest first, today included
 */
public record PracticeReport(AccountId account, String name, Instant opened, BigDecimal startCapital, BigDecimal cash,
                             BigDecimal reserved, BigDecimal positions, BigDecimal total, BigDecimal openResult,
                             BigDecimal realisedResult, BigDecimal result, BigDecimal resultPercent, BigDecimal todayResult,
                             BigDecimal todayPercent, BigDecimal fees, BigDecimal dividends, Instant pricesAsOf,
                             List<PracticeDay> days) {
    public PracticeReport {
        days = List.copyOf(days);
    }

    /** Money a new purchase can use. */
    public BigDecimal available() {
        return cash.subtract(reserved);
    }
}
