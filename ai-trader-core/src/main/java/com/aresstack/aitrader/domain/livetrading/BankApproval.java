package com.aresstack.aitrader.domain.livetrading;

import java.util.Objects;

/** The user's answer to a bank challenge. The response is never logged or persisted. */
public record BankApproval(String challengeId, String response) {
    public BankApproval {
        Objects.requireNonNull(challengeId, "challengeId");
        if (response == null || response.isBlank()) throw new IllegalArgumentException("Freigabe fehlt.");
    }

    @Override public String toString() {
        return "BankApproval[challengeId=" + challengeId + "]";
    }
}
