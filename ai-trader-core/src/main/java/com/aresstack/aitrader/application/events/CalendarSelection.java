package com.aresstack.aitrader.application.events;

/** What the calendar shows: one choice instead of a row of filters. */
public enum CalendarSelection {
    MINE("Meine Werte"),
    IMPORTANT("Wichtiges"),
    REPORTS("Quartalszahlen"),
    ECONOMY("Notenbanken und Konjunktur"),
    DIVIDENDS("Dividenden"),
    /** What else a company announces: general meetings, splits, new shares, its first day at an exchange. */
    COMPANY("Weitere Firmentermine"),
    EXPIRY("Verfallstage"),
    ALL("Alles");

    private final String label;

    CalendarSelection(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Whether an item belongs to the choice. A closed exchange concerns everybody who looks at that day. */
    public boolean shows(CalendarItem item) {
        return switch (this) {
            case ALL -> true;
            case MINE -> mine(item);
            case IMPORTANT -> important(item);
            case REPORTS -> item.group() == CalendarItem.Group.REPORT;
            case ECONOMY -> !item.group().security() && item.group() != CalendarItem.Group.EXPIRY;
            case DIVIDENDS -> item.group() == CalendarItem.Group.EX_DIVIDEND || item.group() == CalendarItem.Group.DIVIDEND_PAYMENT;
            case COMPANY -> item.group() == CalendarItem.Group.MEETING || item.group() == CalendarItem.Group.SPLIT
                    || item.group() == CalendarItem.Group.CAPITAL || item.group() == CalendarItem.Group.LISTING;
            case EXPIRY -> item.group() == CalendarItem.Group.EXPIRY || item.group() == CalendarItem.Group.PRODUCT_END;
        };
    }

    /** A date of an own value; the day a dividend is paid only when the share itself lies in the depot, nobody else gets any money. */
    private static boolean mine(CalendarItem item) {
        return item.mine() && (item.group() != CalendarItem.Group.DIVIDEND_PAYMENT || item.own().relation() == OwnValue.Relation.HELD);
    }

    /** What moves the whole market or an own value: few enough to be read in a minute. */
    private static boolean important(CalendarItem item) {
        if (item.mine() && item.group() != CalendarItem.Group.DIVIDEND_PAYMENT) return true;
        return switch (item.group()) {
            case REPORT, ECONOMY, EXPIRY -> item.size() == CalendarItem.Size.LARGE;
            case CENTRAL_BANK, POLITICS -> item.size() != CalendarItem.Size.SMALL;
            default -> false;
        };
    }
}
