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
        var window = timing == null ? java.util.Optional.<EventWindow>empty() : timing.window();
        if (window.isEmpty() || holding == null) return UNKNOWN;
        var earliest = window.get().earliest();
        var latest = window.get().latest();
        // Over before the entry: a span that ends at the entry instant is over; one instant exactly at the entry is not decidable.
        if (latest.isBefore(holding.entry()) || (latest.equals(holding.entry()) && !window.get().exact())) return OUTSIDE;
        if (!holding.exitPlanned()) return UNKNOWN;
        if (earliest.isAfter(holding.exitLatest()) || (earliest.equals(holding.exitLatest()) && !window.get().exact())) return OUTSIDE;
        if (!earliest.isBefore(holding.entry()) && !latest.isAfter(holding.exitEarliest())) return INSIDE;
        return POSSIBLY;
    }
}
