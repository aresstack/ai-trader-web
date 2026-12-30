package com.aresstack.aitrader.domain.journal;

import java.util.List;

/**
 * Something the user does again and again, found by a fixed rule in the finished trades.
 *
 * @param sentence what the journal noticed, as one sentence
 * @param why      which trades it is read from and how it was counted
 * @param advice   what to do about it
 * @param cost     euros it cost in these trades; zero for a good habit
 * @param lesson   id of the lesson of the trading school about it
 * @param trades   ids of the trades it was read from
 */
public record JournalHabit(Kind kind, String sentence, String why, String advice, double cost, String lesson, List<String> trades) {
    public enum Kind {
        HOLDS_LOSERS, IGNORES_STOP, NO_STOP, SMALL_GAINS, FEES, AVERAGES_DOWN, WORTHLESS_END, HURRIES_BACK, WEAK_REASON, WEAK_PRODUCT, WEAK_SECURITY,
        WEAK_HOUR, DAY_TRADES,
        KEEPS_STOPS, LETS_GAINS_RUN, STRONG_REASON;

        /** Whether it is worth keeping up. */
        public boolean good() {
            return compareTo(KEEPS_STOPS) >= 0;
        }
    }

    public JournalHabit {
        trades = List.copyOf(trades);
    }
}
