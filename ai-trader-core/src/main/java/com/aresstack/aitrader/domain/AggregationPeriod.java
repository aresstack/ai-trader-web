package com.aresstack.aitrader.domain;

public enum AggregationPeriod {
    ONE_SECOND("1s"),
    ONE_MINUTE("1m"),
    FIVE_MINUTES("5m"),
    FIFTEEN_MINUTES("15m"),
    THIRTY_MINUTES("30m"),
    ONE_HOUR("1h"),
    ONE_DAY("1d");

    private final String wireValue;

    AggregationPeriod(String wireValue) { this.wireValue = wireValue; }
    public String wireValue() { return wireValue; }

    /** Nominal length of one interval; a day is 24 hours here, whatever the calendar says. */
    public java.time.Duration length() {
        return switch (this) {
            case ONE_SECOND -> java.time.Duration.ofSeconds(1);
            case ONE_MINUTE -> java.time.Duration.ofMinutes(1);
            case FIVE_MINUTES -> java.time.Duration.ofMinutes(5);
            case FIFTEEN_MINUTES -> java.time.Duration.ofMinutes(15);
            case THIRTY_MINUTES -> java.time.Duration.ofMinutes(30);
            case ONE_HOUR -> java.time.Duration.ofHours(1);
            case ONE_DAY -> java.time.Duration.ofDays(1);
        };
    }

    /** The period with this interval length; a day may be 23 to 25 hours long. Null when none fits. */
    public static AggregationPeriod ofLength(java.time.Duration length) {
        if (length == null) return null;
        for (AggregationPeriod period : values()) {
            if (period != ONE_DAY && period.length().equals(length)) return period;
        }
        long hours = length.toHours();
        return hours >= 23 && hours <= 25 && length.minusHours(hours).isZero() ? ONE_DAY : null;
    }

    @Override public String toString() { return wireValue; }
}
