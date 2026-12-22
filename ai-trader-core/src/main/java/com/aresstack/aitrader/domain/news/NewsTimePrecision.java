package com.aresstack.aitrader.domain.news;

/** How exactly the publication time of an entry is known. */
public enum NewsTimePrecision {
    /** The source states date and time. */
    EXACT,
    /** The source only states the day. */
    DAY,
    /** The source states nothing; the entry is ordered by its first observation. */
    OBSERVED
}
