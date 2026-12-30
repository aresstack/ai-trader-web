package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.domain.evidence.EvidenceSubject;

import java.util.List;

/**
 * A group of signals that can be looked for in a price history. Whatever is reported for a day must be
 * known at the close of that day; nothing later may play a part.
 */
interface SignalSource {
    /** Receives the finds. */
    interface Sink {
        /**
         * @param subject id of the signal
         * @param index   index of the trading day whose close gave it
         */
        void at(String subject, int index);
    }

    List<EvidenceSubject> subjects();

    void find(PriceHistory prices, Sink sink);

    /** What the user can change about these signals, as a text that differs whenever a signal could; empty when nothing. */
    default String choices() {
        return "";
    }
}
