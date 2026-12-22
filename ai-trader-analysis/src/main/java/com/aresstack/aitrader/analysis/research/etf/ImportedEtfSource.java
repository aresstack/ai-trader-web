package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfRawRow;
import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.domain.research.etf.EtfIndexIdentity;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * An imported ETF table as a source. The table stays as it was imported until the next import;
 * a profile sees the rows whose index belongs to its index family or whose name contains one of
 * its search texts. Numbers the table states (ongoing charges, fund assets, turnover) are taken
 * as stated; the share class is read from the name.
 */
public final class ImportedEtfSource implements EtfSourcePort {
    private final String name;
    private final EtfNames names;
    private volatile List<EtfRawRow> rows = List.of();
    private volatile Instant importedAt;

    public ImportedEtfSource(String name, EtfNames names) {
        this.name = name;
        this.names = names;
    }

    /** Replace the table; an import without rows keeps the earlier table. */
    public void replace(List<EtfRawRow> imported, Instant at) {
        if (imported == null || imported.isEmpty()) return;
        rows = List.copyOf(imported);
        importedAt = at;
    }

    public List<EtfRawRow> rows() {
        return rows;
    }

    public Instant importedAt() {
        return importedAt;
    }

    @Override public String name() {
        return name;
    }

    @Override public EtfScreening.Access access() {
        return EtfScreening.Access.TABLE_IMPORT;
    }

    @Override public boolean connected() {
        return importedAt != null;
    }

    @Override public String note() {
        return importedAt == null ? "Noch keine Tabelle eingefügt." : "";
    }

    @Override public Result search(EtfProfile profile) {
        List<EtfProduct> found = new ArrayList<>();
        for (EtfRawRow row : rows) {
            EtfProduct product = product(row);
            if (wanted(product, profile)) found.add(product);
        }
        return new Result(found, importedAt, rows.size() - found.size(), "");
    }

    private boolean wanted(EtfProduct product, EtfProfile profile) {
        if (!profile.indexFamily().isEmpty() && product.index().family().equals(profile.indexFamily())) return true;
        String text = (product.name() + " " + product.index().text() + " " + product.isin() + " " + product.wkn() + " " + product.ticker()).toLowerCase(Locale.ROOT);
        return profile.searchTerms().stream().anyMatch(term -> text.contains(term.toLowerCase(Locale.ROOT)));
    }

    EtfProduct product(EtfRawRow row) {
        return product(row, names, name);
    }

    /** A provider's row as a product: the share class from the name, the stated values and their source on top. */
    static EtfProduct product(EtfRawRow row, EtfNames names, String name) {
        EtfProduct read = names.read(row.isin(), row.wkn(), row.ticker(), row.name(), name);
        Map<String, String> provenance = new LinkedHashMap<>(read.provenance());
        EtfIndexIdentity index = read.index();
        if (!row.indexName().isEmpty()) {
            EtfIndexIdentity stated = names.index(row.indexName());
            if (stated.known()) {
                index = stated;
                provenance.put("Index", name);
            }
        }
        if (row.ongoingCharges() != null) provenance.put("laufende Kosten", name);
        if (row.fundVolume() != null) provenance.put("Fondsvolumen", name);
        if (row.averageVolume() != null) provenance.put("Umsatz", name);
        return new EtfProduct(read.isin(), read.wkn(), read.ticker(), read.name(), read.provider(), index, read.ucits(), read.distribution(),
                read.hedging(), read.hedgeCurrency(), read.replication(), read.leverage(), read.fundCurrency(), row.ongoingCharges(),
                row.fundVolume(), row.averageVolume(), null, Set.of(name), provenance);
    }
}
