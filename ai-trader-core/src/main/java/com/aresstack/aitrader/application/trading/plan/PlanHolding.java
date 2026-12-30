package com.aresstack.aitrader.application.trading.plan;

import com.aresstack.aitrader.domain.events.EventSubject;
import com.aresstack.aitrader.domain.events.HoldingPeriod;
import com.aresstack.aitrader.domain.trading.InstrumentRef;
import com.aresstack.aitrader.domain.trading.data.TradingCalendar;
import com.aresstack.aitrader.domain.trading.plan.Thesis;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;

import java.time.Instant;
import java.time.LocalDate;

/**
 * A plan's planned holding time in the terms of the event calendar, so report dates, dividends
 * and economic figures can be set against it: from the entry to the earlier of the thesis
 * deadline and the end of the planned holding time in trading days.
 */
public final class PlanHolding {
    private PlanHolding() {
    }

    /**
     * @param entry when the position is or would be opened
     * @return the span in which the plan intends to be out again; open when the plan names neither a deadline nor a holding time
     */
    public static HoldingPeriod of(TradePlan plan, Instant entry, TradingCalendar calendar) {
        return of(plan.versionAt(entry).orElse(plan.current()).thesis(), entry, calendar);
    }

    /** The same by what the user thinks now, e.g. after the plan was extended. */
    public static HoldingPeriod of(Thesis thesis, Instant entry, TradingCalendar calendar) {
        Instant latest = null;
        if (thesis.maxHoldingDays() > 0) {
            LocalDate lastDay = calendar.plusTradingDays(calendar.dayOf(entry), thesis.maxHoldingDays());
            latest = calendar.sessionEnd(lastDay);
        }
        if (thesis.deadline() != null) {
            Instant deadline = calendar.sessionEnd(thesis.deadline());
            if (latest == null || deadline.isBefore(latest)) latest = deadline;
        }
        if (latest == null) return HoldingPeriod.open(entry);
        return latest.isAfter(entry) ? HoldingPeriod.exitBetween(entry, entry, latest) : HoldingPeriod.until(entry, entry);
    }

    /** The company the plan is about, by what the plan knows of its underlying. */
    public static EventSubject subject(TradePlan plan) {
        InstrumentRef underlying = plan.underlyingInstrument();
        return EventSubject.company("", underlying.isin(), underlying.name());
    }
}
