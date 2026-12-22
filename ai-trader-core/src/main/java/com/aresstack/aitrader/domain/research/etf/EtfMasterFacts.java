package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * What a master data page states about one share class, as far as it was recognised. A value the
 * page does not state stays empty, {@code null} or UNKNOWN; nothing is derived or guessed here.
 *
 * @param isin           the share class the page was asked for
 * @param name           fund name as the page titles it
 * @param provider       fund company
 * @param benchmark      index or benchmark text as stated
 * @param ongoingCharges ongoing charges in percent per year
 * @param fundVolume     fund volume in its stated currency
 * @param fundCurrency   fund currency
 * @param domicile       fund domicile as stated
 * @param source         name of the source for the provenance of each value
 * @param url            the page that was read
 * @param readAt         when it was read
 * @param stated         the recognised label and value pairs verbatim, for display and diagnosis
 */
public record EtfMasterFacts(String isin, String name, String provider, String benchmark, EtfProduct.Ucits ucits,
                             EtfProduct.Distribution distribution, EtfProduct.Replication replication, BigDecimal ongoingCharges,
                             Money fundVolume, String fundCurrency, String domicile, String source, String url, Instant readAt,
                             Map<String, String> stated) {
    public EtfMasterFacts {
        Objects.requireNonNull(isin, "isin");
        name = name == null ? "" : name.strip();
        provider = provider == null ? "" : provider.strip();
        benchmark = benchmark == null ? "" : benchmark.strip();
        ucits = ucits == null ? EtfProduct.Ucits.UNKNOWN : ucits;
        distribution = distribution == null ? EtfProduct.Distribution.UNKNOWN : distribution;
        replication = replication == null ? EtfProduct.Replication.UNKNOWN : replication;
        fundCurrency = fundCurrency == null ? "" : fundCurrency.strip();
        domicile = domicile == null ? "" : domicile.strip();
        source = source == null ? "" : source;
        url = url == null ? "" : url;
        Objects.requireNonNull(readAt, "readAt");
        stated = stated == null ? Map.of() : java.util.Collections.unmodifiableMap(new LinkedHashMap<>(stated));
    }

    /** Whether the page stated anything beyond a name; a page without is not worth keeping. */
    public boolean informative() {
        return !provider.isEmpty() || !benchmark.isEmpty() || ucits != EtfProduct.Ucits.UNKNOWN || distribution != EtfProduct.Distribution.UNKNOWN
                || replication != EtfProduct.Replication.UNKNOWN || ongoingCharges != null || fundVolume != null || !fundCurrency.isEmpty();
    }
}
