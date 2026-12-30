package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.application.sources.NotCovered;
import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystRating;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Reads a provider's information pages about one security. Implementations may drive a
 * browser and may use an authorised customer session when one exists; they must report what
 * they could not read instead of inventing it. Slow; call from a worker thread.
 */
public interface SecurityInfoPort {
    SecurityFundamentals collectFundamentals(String isin);

    AnalystOpinions collectAnalysts(String isin);

    /**
     * The report behind one call: its reason, its source and how often the house was right.
     *
     * @param rating the call as {@link #collectAnalysts} gave it, with its link
     * @throws IllegalStateException with a sentence for the user when it cannot be read; {@link NotCovered} when there is none
     */
    default AnalystReport collectReport(String isin, AnalystRating rating) {
        throw new NotCovered("Zu dieser Bewertung gibt es keinen Bericht.");
    }

    /**
     * How often each house was right, in one go where the provider compares them; empty where it does not.
     *
     * @param rating a call whose page leads to the comparison
     */
    default HouseComparison compareHouses(String isin, AnalystRating rating) {
        return HouseComparison.NONE;
    }

    /** What to leave between two pages that are read without anybody waiting for them. */
    default Duration pause() {
        return Duration.ZERO;
    }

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

    /**
     * True when the snapshot lacks parts this port reads nowadays. They may simply not exist for the security, so this
     * is worth one new attempt per login and not one per look.
     */
    default boolean mayHoldMore(SecurityFundamentals snapshot) {
        return false;
    }

    /** The same for ratings. */
    default boolean mayHoldMore(AnalystOpinions snapshot) {
        return false;
    }

    /** When the current authorised session began; empty without one or when unknown. */
    default Optional<Instant> authenticatedSince() {
        return Optional.empty();
    }
}
