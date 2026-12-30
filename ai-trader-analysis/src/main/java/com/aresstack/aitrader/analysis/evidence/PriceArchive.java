package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.application.evidence.ShareSignals;
import com.aresstack.aitrader.domain.evidence.Situation;

import java.util.List;
import java.util.Optional;

/** The daily prices the measurement works on. Called from several threads at once. */
public interface PriceArchive {
    record Listed(String isin, String name, Situation.Market market) {
        public String key() {
            return ShareSignals.key(market.id(), isin);
        }
    }

    /** Every share to measure; a security that belongs to several markets appears once. Empty while nothing is known. */
    List<Listed> shares();

    /** What is stored of the share; empty while there is nothing. Never asks a source. */
    Optional<PriceHistory> prices(Listed share);
}
