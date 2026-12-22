package com.aresstack.aitrader.domain.insider;

import java.time.LocalDate;
import java.util.List;

/**
 * Counts of a period, without any judgement. Persons are counted, not report lines.
 *
 * @param from           first transaction day of the period, inclusive; null for no lower bound
 * @param to             last transaction day of the period, inclusive; null for no upper bound
 * @param buyers         distinct persons with at least one executed purchase, in order of their first purchase
 * @param sellers        distinct persons with at least one executed sale
 * @param purchases      executed purchase lines
 * @param sales          executed sale lines
 * @param plannedSales   announced sales that are not executions
 * @param optionExercises option exercises; not counted as purchases
 * @param grants         grants by the company
 * @param other          other known kinds
 * @param unknown        lines whose code is not known
 */
public record InsiderSummary(LocalDate from, LocalDate to, List<String> buyers, List<String> sellers, int purchases,
                             int sales, int plannedSales, int optionExercises, int grants, int other, int unknown) {
    public InsiderSummary {
        buyers = List.copyOf(buyers);
        sellers = List.copyOf(sellers);
    }

    /** Several different persons bought in the period. */
    public boolean severalBuyers() {
        return buyers.size() >= 2;
    }
}
