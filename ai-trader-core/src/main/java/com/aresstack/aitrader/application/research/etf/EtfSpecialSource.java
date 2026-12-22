package com.aresstack.aitrader.application.research.etf;

import com.aresstack.aitrader.domain.research.etf.EtfSpecial;

import java.util.List;

/**
 * The broker's ETF promotions a person entered or confirmed. Without a source there is no
 * promotion: a purchase is then priced by the regular tariff, never assumed to be free.
 */
public interface EtfSpecialSource {
    List<EtfSpecial> load();

    void save(List<EtfSpecial> specials);

    static EtfSpecialSource inMemory() {
        return new EtfSpecialSource() {
            private volatile List<EtfSpecial> values = List.of();

            @Override public List<EtfSpecial> load() { return values; }

            @Override public void save(List<EtfSpecial> specials) { values = List.copyOf(specials); }
        };
    }
}
