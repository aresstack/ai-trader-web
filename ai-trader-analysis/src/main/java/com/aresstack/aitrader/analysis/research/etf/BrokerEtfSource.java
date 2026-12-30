package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.InstrumentSearchResult;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The broker's own universe as an ETF source: the instrument search answers the profile's search
 * texts, hits that are no fund or do not call themselves an ETF are left out, and the share class
 * is read from the name the broker delivers. Every product found here is tradable at the broker.
 */
public final class BrokerEtfSource implements EtfSourcePort {
    private final String name;
    private final InstrumentSearchPort search;
    private final EtfNames names;
    private final Clock clock;

    public BrokerEtfSource(String name, InstrumentSearchPort search, EtfNames names, Clock clock) {
        this.name = name;
        this.search = search;
        this.names = names;
        this.clock = clock;
    }

    @Override public String name() {
        return name;
    }

    @Override public EtfScreening.Access access() {
        return EtfScreening.Access.AUTOMATIC;
    }

    @Override public Result search(EtfProfile profile) {
        Map<String, EtfProduct> found = new LinkedHashMap<>();
        int dropped = 0;
        List<String> notes = new ArrayList<>();
        for (String term : profile.searchTerms()) {
            InstrumentSearchResult result = search.find(term);
            if (!result.complete()) {
                notes.add("„" + term + "“: " + result.instruments().size() + " von " + result.totalHits() + " Treffern aufgelöst");
            }
            for (Instrument instrument : result.instruments()) {
                if (!etf(instrument)) {
                    dropped++;
                    continue;
                }
                EtfProduct product = names.read(instrument.isin(), instrument.wkn(), "", instrument.name(), name).withInstrument(instrument);
                found.merge(product.key(), product, (first, second) -> first);
            }
        }
        return new Result(List.copyOf(found.values()), clock.instant(), dropped, String.join("; ", notes));
    }

    /** A fund by the broker's category, or without one, that calls itself an ETF; for gold and other commodities an ETC. */
    public static boolean etf(Instrument instrument) {
        String type = instrument.type().toLowerCase(Locale.ROOT);
        boolean traded = type.contains("etf") || type.contains("etc"), fund = traded || type.isEmpty() || type.contains("fonds") || type.contains("fund");
        if (instrument.isin().isEmpty() && instrument.wkn().isEmpty()) return false;
        return fund && (traded || EtfNames.looksLikeEtf(instrument.name()));
    }
}
