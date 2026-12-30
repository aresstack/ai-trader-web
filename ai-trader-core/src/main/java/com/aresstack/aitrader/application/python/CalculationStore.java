package com.aresstack.aitrader.application.python;

import java.util.List;

/** Keeps calculations beyond the end of the program. */
public interface CalculationStore {
    /** All that can be read; a damaged one is left out. */
    List<Calculation> load();

    /** Keeps one; an earlier one of the same number is replaced. */
    void save(Calculation calculation);

    void delete(int number);
}
