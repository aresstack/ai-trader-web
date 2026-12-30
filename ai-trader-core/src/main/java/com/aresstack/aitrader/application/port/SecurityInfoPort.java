package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.SecurityFundamentals;

/**
 * Reads a provider's information pages about one security. Implementations may drive a
 * browser and may use an authorised customer session when one exists; they must report what
 * they could not read instead of inventing it. Slow; call from a worker thread.
 */
public interface SecurityInfoPort {
    SecurityFundamentals collectFundamentals(String isin);

    AnalystOpinions collectAnalysts(String isin);

    /** True when the port currently has an authorised session for protected sections. */
    default boolean authenticated() {
        return false;
    }

    /** True when one of several sources could not be read for this snapshot, so it holds less than it could. */
    default boolean partial(SecurityFundamentals snapshot) {
        return false;
    }

    /**
     * True when the port can read more now than this stored snapshot holds, e.g. because a source was added since or
     * one could not be read then; such a snapshot is collected again before its age demands it.
     */
    default boolean incomplete(SecurityFundamentals snapshot) {
        return false;
    }

    /** When the current authorised session began; empty without one or when unknown. */
    default java.util.Optional<java.time.Instant> authenticatedSince() {
        return java.util.Optional.empty();
    }
}
