package com.aresstack.aitrader.application.trading;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Read-only lock in front of all binding order operations.
 *
 * <p>A new gate is always locked. Trading is only enabled by an explicit call that names who
 * approved it, typically a menu action of the user; nothing enables it implicitly, and nothing
 * persists the enabled state between application runs.
 */
public final class TradingGate {
    private final AtomicReference<String> approval = new AtomicReference<>();

    /** Enable binding operations; {@code approvedBy} documents the explicit approval. */
    public void enable(String approvedBy) {
        Objects.requireNonNull(approvedBy, "approvedBy");
        if (approvedBy.isBlank()) throw new IllegalArgumentException("Trading needs an explicit approval.");
        approval.set(approvedBy);
    }

    /** Return to the read-only default. */
    public void lock() {
        approval.set(null);
    }

    public boolean enabled() {
        return approval.get() != null;
    }
}
