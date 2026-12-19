package com.aresstack.aitrader.domain.livetrading;

import java.util.Objects;

/** Trading partner (market maker or issuer) that answers LiveTrading quote requests off exchange. */
public record QuotePartner(String id, String name) {
    public QuotePartner {
        Objects.requireNonNull(id, "id");
        if (id.isBlank()) throw new IllegalArgumentException("Partner id must not be blank.");
        name = name == null || name.isBlank() ? id : name;
    }

    @Override public String toString() {
        return name;
    }
}
