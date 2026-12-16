package com.aresstack.aitrader.domain;

import java.util.Objects;

public final class AccountId {
    private final String value;
    public AccountId(String value) {
        if (value == null || value.trim().isEmpty()) throw new IllegalArgumentException("Account ID is required.");
        this.value = value;
    }
    public String value() { return value; }
    @Override public boolean equals(Object other) {
        return other instanceof AccountId && value.equals(((AccountId) other).value);
    }
    @Override public int hashCode() { return Objects.hash(value); }
    @Override public String toString() { return "Konto"; }
}
