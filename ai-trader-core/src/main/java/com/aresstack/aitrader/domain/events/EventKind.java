package com.aresstack.aitrader.domain.events;

/** What kind of dated event the calendar holds. Related events stay separate entries, never one merged date. */
public enum EventKind {
    /** Publication of the company's figures. */
    EARNINGS_RELEASE("Quartalszahlen"),
    /** The conference call about the figures; a separate event with its own time. */
    EARNINGS_CALL("Telefonkonferenz"),
    /** First day the share trades without the dividend. */
    EX_DIVIDEND("Ex-Dividende"),
    /** Day the dividend is paid; never the same entry as the ex day. */
    DIVIDEND_PAYMENT("Dividendenzahlung"),
    /** General meeting of the shareholders, ordinary or extraordinary. */
    GENERAL_MEETING("Hauptversammlung"),
    /** One share becomes several, or several become one; the value of a holding stays the same. */
    STOCK_SPLIT("Aktiensplit"),
    /** New shares, subscription rights, a part of the company that goes its own way. */
    CAPITAL_MEASURE("Kapitalmaßnahme"),
    /** First day of a company at an exchange. */
    LISTING("Börsengang"),
    /** Publication of an economic figure of a country or region. */
    ECONOMIC_RELEASE("Wirtschaftsdaten"),
    /** A central bank decides on its interest rates; the subject is its country or the euro area. */
    CENTRAL_BANK("Notenbanksitzung"),
    /** Elections, summits, deadlines for tariffs and laws. */
    POLITICS("Politik"),
    /** Options and futures of an exchange expire; the subject is the exchange's country. */
    EXPIRY("Verfallstag"),
    /** The exchanges of a country stay closed; the source's words name the holiday. */
    EXCHANGE_HOLIDAY("Börse geschlossen");

    private final String label;

    EventKind(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    public boolean earnings() {
        return this == EARNINGS_RELEASE || this == EARNINGS_CALL;
    }

    public boolean dividend() {
        return this == EX_DIVIDEND || this == DIVIDEND_PAYMENT;
    }

    /**
     * Dates of a country rather than of a company. Several of them can fall on one day, so they are told
     * apart by what they are called ({@link EventDetails.Economic#title()}).
     */
    public boolean titled() {
        return this == ECONOMIC_RELEASE || this == CENTRAL_BANK || this == POLITICS || this == EXPIRY || this == EXCHANGE_HOLIDAY;
    }
}
