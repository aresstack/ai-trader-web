package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSearchPort;
import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.domain.research.etf.EtfIndexIdentity;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A provider's own fund search as an ETF source: every search text of the profile is asked, the
 * rows are joined by share class and hits that do not call themselves an ETF are left out. A
 * text whose search fails is named in the note while the other texts still count; only when
 * every text fails does the source fail.
 */
public final class SearchedEtfSource implements EtfSourcePort {
    private final EtfSearchPort search;
    private final EtfNames names;
    private final Clock clock;

    public SearchedEtfSource(EtfSearchPort search, EtfNames names, Clock clock) {
        this.search = search;
        this.names = names;
        this.clock = clock;
    }

    @Override public String name() {
        return search.name();
    }

    @Override public EtfScreening.Access access() {
        return EtfScreening.Access.AUTOMATIC;
    }

    @Override public boolean connected() {
        return search.available();
    }

    @Override public String note() {
        return search.note();
    }

    @Override public Result search(EtfProfile profile) {
        Map<String, EtfProduct> found = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        RuntimeException last = null;
        int dropped = 0;
        int answered = 0;
        for (String term : profile.searchTerms()) {
            List<EtfRawRow> rows;
            try {
                rows = search.find(term);
                answered++;
            } catch (RuntimeException failure) {
                last = failure;
                notes.add("„" + term + "“: " + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                continue;
            }
            for (EtfRawRow row : rows) {
                if (!row.identified() || !EtfNames.looksLikeEtf(row.name())) {
                    dropped++;
                    continue;
                }
                EtfProduct product = product(row);
                found.merge(product.key(), product, (first, second) -> first);
            }
        }
        if (answered == 0 && last != null) throw last;
        return new Result(List.copyOf(found.values()), clock.instant(), dropped, String.join("; ", notes));
    }

    /** A provider's row as a product: the share class from the name, the stated values and their source on top. */
    private EtfProduct product(EtfRawRow row) {
        String source = search.name();
        EtfProduct read = names.read(row.isin(), row.wkn(), row.ticker(), row.name(), source);
        Map<String, String> provenance = new LinkedHashMap<>(read.provenance());
        EtfIndexIdentity index = read.index();
        if (!row.indexName().isEmpty()) {
            EtfIndexIdentity stated = names.index(row.indexName());
            if (stated.known()) {
                index = stated;
                provenance.put("Index", source);
            }
        }
        if (row.ongoingCharges() != null) provenance.put("laufende Kosten", source);
        if (row.fundVolume() != null) provenance.put("Fondsvolumen", source);
        if (row.averageVolume() != null) provenance.put("Umsatz", source);
        return new EtfProduct(read.isin(), read.wkn(), read.ticker(), read.name(), read.provider(), index, read.ucits(), read.distribution(),
                read.hedging(), read.hedgeCurrency(), read.replication(), read.leverage(), read.fundCurrency(), row.ongoingCharges(),
                row.fundVolume(), row.averageVolume(), null, Set.of(source), provenance);
    }
}
