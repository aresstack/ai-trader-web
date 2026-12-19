package com.aresstack.aitrader.domain.livetrading;

import java.util.Objects;

/** Approval challenge issued by the bank (e.g. photoTAN) for one binding acceptance. */
public record BankChallenge(String id, String quoteId, String method, String instruction) {
    public BankChallenge {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(quoteId, "quoteId");
        method = method == null ? "" : method;
        instruction = instruction == null ? "" : instruction;
    }
}
