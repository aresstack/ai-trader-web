package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * One dividend as the provider lists it, historical or announced.
 *
 * @param period   fiscal year or the provider's period label
 * @param date     payment or ex date when shown, otherwise null
 * @param amount   dividend per share, null when the provider shows no figure
 * @param currency currency as shown
 * @param yield    dividend yield in percent when shown
 * @param note     the provider's remark, e.g. "Schätzung" or the dividend type
 */
public record DividendRecord(String period, LocalDate date, BigDecimal amount, String currency, BigDecimal yield, String note) {
    public DividendRecord {
        period = period == null ? "" : period;
        currency = currency == null ? "" : currency;
        note = note == null ? "" : note;
    }
}
