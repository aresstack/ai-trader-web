package com.aresstack.aitrader.domain.trading.history;

import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Objects;
import java.util.Optional;

/**
 * One buy or sell as an export file states it. Trade, booking and tax date stay separate; an
 * execution time exists only when the file has one. Turnover, rounded price, taxes, costs and the
 * reported tax result are kept apart: a difference between them alone proves no fee. Two rows
 * with equal values are two executions unless the file itself marks them as one.
 *
 * @param id            stable id: checksum of the file, source line and row content
 * @param sourceLine    1-based line in the file
 * @param account       account label as the file names it; empty when it names none
 * @param price         price per piece as printed, possibly rounded
 * @param turnover      booked amount as printed, unsigned
 * @param costs         costs when the file states them
 * @param taxes         taxes when the file states them
 * @param reportedTaxResult the tax profit or loss the file reports for a sale
 * @param orderId       order or execution reference when the file has one
 */
public record ImportedTrade(String id, ImportSource source, int sourceLine, String account, InstrumentRef instrument,
                            OrderDraft.Side side, BigDecimal quantity, BigDecimal price, Money turnover,
                            LocalDate tradeDate, LocalDate bookingDate, LocalDate taxDate,
                            Optional<LocalDateTime> executionTime, Optional<Money> costs, Optional<Money> taxes,
                            Optional<Money> reportedTaxResult, String orderId) {
    public ImportedTrade {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(source, "source");
        account = account == null ? "" : account;
        Objects.requireNonNull(instrument, "instrument");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(quantity, "quantity");
        executionTime = executionTime == null ? Optional.empty() : executionTime;
        costs = costs == null ? Optional.empty() : costs;
        taxes = taxes == null ? Optional.empty() : taxes;
        reportedTaxResult = reportedTaxResult == null ? Optional.empty() : reportedTaxResult;
        orderId = orderId == null ? "" : orderId;
    }
}
