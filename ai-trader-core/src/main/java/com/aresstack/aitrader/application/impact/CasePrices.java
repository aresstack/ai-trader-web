package com.aresstack.aitrader.application.impact;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

/** Where the closing prices around an event come from. Implementations never ask a source, they read what is stored. */
@FunctionalInterface
public interface CasePrices {
    /**
     * The newest daily closes of one share, oldest first.
     *
     * @param days   trading days as days since 1970, as {@link LocalDate#toEpochDay()} gives them
     * @param closes the closing prices; the last one still moves while the exchange is open
     */
    record Closes(String currency, long[] days, double[] closes) {
        public Closes {
            currency = currency == null ? "" : currency;
            if (days.length != closes.length) throw new IllegalArgumentException("A price for every day is needed.");
        }

        public boolean isEmpty() {
            return days.length == 0;
        }

        public LocalDate day(int index) {
            return LocalDate.ofEpochDay(days[index]);
        }

        /** Position of the last trading day that is not after the given one; -1 when all are. */
        int upTo(LocalDate day) {
            int found = Arrays.binarySearch(days, day.toEpochDay());
            return found >= 0 ? found : -found - 2;
        }
    }

    /** Empty when nothing is stored. Reads from disk: call from a worker. */
    Optional<Closes> closes(Company company);
}
