package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.AnalystOpinions;

import java.util.Optional;

/** Analysts' ratings of a share from a service outside the broker. Slow; call from a worker thread. */
public interface AnalystRatingsPort {
    /** Name of the source as the user reads it. */
    String label();

    /**
     * @param isin the security
     * @param name the company's name as far as known; may be empty
     * @return empty when the service does not cover the security
     * @throws IllegalStateException with a readable reason when the service is not set up or could not be read
     */
    Optional<AnalystOpinions> ratings(String isin, String name);
}
