package com.aresstack.aitrader.application.port;

import com.aresstack.aitrader.domain.AnalystOpinions;
import com.aresstack.aitrader.domain.AnalystReport;
import com.aresstack.aitrader.domain.HouseComparison;
import com.aresstack.aitrader.domain.SecurityFundamentals;

import java.util.List;
import java.util.Optional;

/**
 * Persists collected security information: every fundamentals and analyst snapshot per ISIN,
 * appended and never overwritten, so past estimates and past ratings remain comparable.
 */
public interface SecurityInfoStore {
    Optional<SecurityFundamentals> latestFundamentals(String isin);

    /** All fundamentals snapshots of a security, newest first. */
    List<SecurityFundamentals> fundamentalsHistory(String isin);

    void appendFundamentals(SecurityFundamentals snapshot);

    Optional<AnalystOpinions> latestAnalysts(String isin);

    /** All analyst snapshots of a security, newest first. */
    List<AnalystOpinions> analystHistory(String isin);

    void appendAnalysts(AnalystOpinions snapshot);

    /** The reports behind calls on this security that were read so far, newest first. */
    default List<AnalystReport> reports(String isin) {
        return List.of();
    }

    default void keepReport(String isin, AnalystReport report) {
    }

    /** What is known of the research houses, whichever security it was read with. */
    default HouseComparison houses() {
        return HouseComparison.NONE;
    }

    /** Replaces what is known of the houses. */
    default void keepHouses(HouseComparison houses) {
    }
}
