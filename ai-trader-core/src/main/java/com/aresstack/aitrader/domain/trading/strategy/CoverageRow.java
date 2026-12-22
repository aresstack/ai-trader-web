package com.aresstack.aitrader.domain.trading.strategy;

/**
 * One row of the coverage matrix for the strategy catalogue of issue #37 plus the event rebound.
 *
 * @param name       the strategy as the issue names it
 * @param strategyId id in this catalogue; empty when not implemented
 * @param note       definition used, library support or the reason it is left out
 */
public record CoverageRow(int number, String name, Status status, String strategyId, String note) {
    public enum Status { IMPLEMENTED, PLANNED, NOT_DEFINABLE }
}
