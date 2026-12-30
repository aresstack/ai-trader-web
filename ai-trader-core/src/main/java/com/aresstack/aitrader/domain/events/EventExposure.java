package com.aresstack.aitrader.domain.events;

/**
 * Whether an event falls into a planned holding period. A statement about time only: it never
 * blocks an order, least of all a sale.
 */
public enum EventExposure {
    /** The event certainly happens while the position is held. */
    INSIDE("innerhalb"),
    /** The event certainly happens before the entry or after the exit. */
    OUTSIDE("außerhalb"),
    /** The spans overlap, but exit or event time are not pinned down enough to decide. */
    POSSIBLY("möglicherweise"),
    /** The event has no date, or the exit is open. */
    UNKNOWN("unbekannt");

    private final String label;

    EventExposure(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /**
     * Compares the span of the event with the holding period, both as instants, so a report after
     * the US close and an exit in the German evening are compared correctly.
     */
    public static EventExposure of(EventTiming timing, HoldingPeriod holding) {
        return of(timing == null ? null : timing.window().orElse(null), holding);
    }

    /** The same for a day that is only guessed and may come out so many days earlier or later. */
    public static EventExposure around(EventTiming timing, int days, HoldingPeriod holding) {
        if (timing == null || !timing.dated()) return UNKNOWN;
        var first = timing.date().minusDays(days).atStartOfDay(timing.marketZone()).toInstant();
        var last = timing.date().plusDays(days + 1).atStartOfDay(timing.marketZone()).toInstant();
        return of(new EventWindow(first, last), holding);
    }

    private static EventExposure of(EventWindow window, HoldingPeriod holding) {
        if (window == null || holding == null) return UNKNOWN;
        var earliest = window.earliest();
        var latest = window.latest();
        // Over before the entry: a span that ends at the entry instant is over; one instant exactly at the entry is not decidable.
        if (latest.isBefore(holding.entry()) || (latest.equals(holding.entry()) && !window.exact())) return OUTSIDE;
        if (!holding.exitPlanned()) return UNKNOWN;
        if (earliest.isAfter(holding.exitLatest()) || (earliest.equals(holding.exitLatest()) && !window.exact())) return OUTSIDE;
        if (!earliest.isBefore(holding.entry()) && !latest.isAfter(holding.exitEarliest())) return INSIDE;
        return POSSIBLY;
    }
}
