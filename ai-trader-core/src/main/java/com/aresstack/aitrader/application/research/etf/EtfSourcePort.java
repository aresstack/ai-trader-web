package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;

import java.time.Instant;
import java.util.List;

/**
 * One source of exchange-traded funds: the broker's own universe, an external screener or an
 * imported table. A source reports what it found for a profile and never fills gaps with guesses.
 * Slow; call from a worker thread. A failure is thrown and stays the failure of this source alone.
 */
public interface EtfSourcePort {
    /** Short name shown with every value of this source, e.g. "comdirect". */
    String name();

    /** How this source is connected. */
    EtfScreening.Access access();

    /** Whether the source can be asked at all in this environment; a reason is in {@link #note()} when not. */
    default boolean connected() {
        return true;
    }

    /** Remark about the connection, e.g. why the source is not connected. */
    default String note() {
        return "";
    }

    Result search(EtfProfile profile);

    /**
     * @param products the share classes found, in the source's order
     * @param asOf     moment the source was read
     * @param dropped  hits left out because they are no ETF
     * @param note     remark of the source, e.g. an incomplete result
     */
    record Result(List<EtfProduct> products, Instant asOf, int dropped, String note) {
        public Result {
            products = products == null ? List.of() : List.copyOf(products);
            java.util.Objects.requireNonNull(asOf, "asOf");
            note = note == null ? "" : note;
        }
    }
}
