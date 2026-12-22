package com.aresstack.aitrader.domain.research.screener;

import java.time.LocalDate;

/**
 * The earnings date shown for one screener hit after the broker's own date and the screener's
 * value were put together. Every supplemented field names its source.
 *
 * @param date        the day shown; null when unknown
 * @param phase       market phase of the report
 * @param dateSource  where the date comes from; empty when unknown
 * @param phaseSource where the market phase comes from; empty when unknown
 * @param status      past, today, upcoming or unknown relative to the US trading day
 * @param nextReport  true only when the date is a confirmed coming (or today's) report
 * @param conflict    description of two contradicting statements about the same report; empty when none
 * @param raw         the screener's original text
 */
public record EarningsInfo(LocalDate date, EarningsDate.Phase phase, String dateSource, String phaseSource,
                           EarningsDate.Status status, boolean nextReport, String conflict, String raw) {
    public EarningsInfo {
        phase = phase == null ? EarningsDate.Phase.UNKNOWN : phase;
        dateSource = dateSource == null ? "" : dateSource;
        phaseSource = phaseSource == null ? "" : phaseSource;
        status = status == null ? EarningsDate.Status.UNKNOWN : status;
        conflict = conflict == null ? "" : conflict;
        raw = raw == null ? "" : raw;
    }

    public boolean conflicting() {
        return !conflict.isEmpty();
    }

    /** Days until the report for a countdown; null when the date is unknown. */
    public Long daysFrom(LocalDate today) {
        return date == null ? null : java.time.temporal.ChronoUnit.DAYS.between(today, date);
    }
}
