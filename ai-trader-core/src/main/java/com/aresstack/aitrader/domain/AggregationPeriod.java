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

    @Override public String toString() { return wireValue; }
}
