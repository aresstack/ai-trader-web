package com.aresstack.aitrader.application.trading;

/** Binding operation that a preview prepares. Repeating an order is a new {@link #PLACE}. */
public enum OrderOperation {
    PLACE, CHANGE, CANCEL
}
