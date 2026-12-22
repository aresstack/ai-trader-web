package com.aresstack.aitrader.application.events;

import java.util.Optional;

/**
 * What the calendar knows about a company's report dates at one moment.
 *
 * @param next    the report today or ahead; empty when none is known. A past date never appears here.
 * @param last    the most recent past report; empty when none is known
 * @param undated a source's wording without an unambiguous day, shown as is and without countdown
 */
public record EarningsOutlook(CalendarEntry.When state, Optional<CalendarEntry> next, Optional<CalendarEntry> last,
                              Optional<CalendarEntry> undated) {
    public static EarningsOutlook unknown() {
        return new EarningsOutlook(CalendarEntry.When.UNKNOWN, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /** The entry a list would show: the next report, else the last one, else the undated wording. */
    public Optional<CalendarEntry> shown() {
        return next.or(() -> last).or(() -> undated);
    }

    public String conflict() {
        return shown().map(CalendarEntry::conflict).orElse("");
    }
}
