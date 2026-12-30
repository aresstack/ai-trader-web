package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.util.Optional;

/**
 * The figures companies themselves filed with an authority, e.g. with the SEC: an official source next to the
 * broker's information pages. Slow; call from a worker thread.
 */
public interface CompanyReportsPort {
    /** Name of the source as the user reads it. */
    String label();

    /**
     * @param isin the security
     * @param name the company's name as the broker writes it; may be empty
     * @return empty when the authority has no figures of this company
     * @throws IllegalStateException with a readable reason when the source could not be read
     */
    Optional<Reports> reports(String isin, String name);

    /**
     * @param certain false when the company was found by its name only, so another one of a similar name is possible
     */
    record Reports(SecurityFundamentals figures, boolean certain) {
    }
}
