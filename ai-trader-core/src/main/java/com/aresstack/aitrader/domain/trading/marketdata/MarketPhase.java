package com.aresstack.aitrader.domain.trading.marketdata;

import com.aresstack.aitrader.domain.trading.data.TradingCalendar;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

/** Where the reference market of an underlying stands in its day. */
public enum MarketPhase {
    PRE_MARKET("Vorbörse"),
    REGULAR("Handelszeit"),
    POST_MARKET("Nachbörse"),
    CLOSED("geschlossen"),
    UNKNOWN("unbekannt");

    private final String label;

    MarketPhase(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** The phase by the session times of a calendar; before the open and after the close of a trading day count as pre and post market. */
    public static MarketPhase of(TradingCalendar calendar, Instant at) {
        if (calendar == null || at == null) return UNKNOWN;
        LocalDate day = calendar.dayOf(at);
        if (!calendar.tradingDay(day)) return CLOSED;
        LocalTime time = at.atZone(calendar.zone()).toLocalTime();
        if (time.isBefore(calendar.sessionOpen(day))) return PRE_MARKET;
        if (!time.isBefore(calendar.sessionClose(day))) return POST_MARKET;
        return REGULAR;
    }
}
