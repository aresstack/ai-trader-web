package com.aresstack.aitrader.domain.research.etf;

import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.trading.Money;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * One share class of an exchange-traded fund. The ISIN identifies the share class; two classes of
 * the same fund (accumulating and distributing, hedged and unhedged) are two products.
 *
 * @param ticker         exchange symbol where the source lists one (US products); empty otherwise
 * @param provider       fund company, e.g. "iShares"; empty when unknown
 * @param index          the tracked index as far as it could be read
 * @param hedgeCurrency  currency a hedged class is hedged into; empty when unhedged or unknown
 * @param fundCurrency   currency of the share class; never the trading currency of a listing
 * @param ongoingCharges ongoing charges in percent per year; {@code null} when no source stated them
 * @param fundVolume     assets of the fund; {@code null} when no source stated them
 * @param averageVolume  average daily turnover in shares at the source's market; {@code null} when unknown
 * @param instrument     the broker's instrument when the product was found in the broker's universe
 * @param sources        names of the sources that listed the product
 * @param provenance     where each stated attribute came from, keyed by attribute name
 */
public record EtfProduct(String isin, String wkn, String ticker, String name, String provider, EtfIndexIdentity index,
                         Ucits ucits, Distribution distribution, Hedging hedging, String hedgeCurrency,
                         Replication replication, Leverage leverage, String fundCurrency, BigDecimal ongoingCharges,
                         Money fundVolume, BigDecimal averageVolume, Optional<Instrument> instrument,
                         Set<String> sources, Map<String, String> provenance) {
    public enum Ucits {
        YES("UCITS"), NO("kein UCITS"), UNKNOWN("offen");

        private final String label;

        Ucits(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum Distribution {
        ACCUMULATING("thesaurierend"), DISTRIBUTING("ausschüttend"), UNKNOWN("offen");

        private final String label;

        Distribution(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum Hedging {
        UNHEDGED("ohne Absicherung"), HEDGED("währungsgesichert"), UNKNOWN("offen");

        private final String label;

        Hedging(String label) { this.label = label; }

        public String label() { return label; }
    }

    public enum Replication {
        PHYSICAL("physisch"), SAMPLING("physisch (Sampling)"), SYNTHETIC("synthetisch"), UNKNOWN("offen");

        private final String label;

        Replication(String label) { this.label = label; }

        public String label() { return label; }
    }

    /** Whether the fund multiplies or inverts the index; such funds are never a plain index hit. */
    public enum Leverage {
        NONE(""), LEVERAGED("gehebelt"), INVERSE("invers"), UNKNOWN("offen");

        private final String label;

        Leverage(String label) { this.label = label; }

        public String label() { return label; }

        public boolean plain() { return this == NONE; }
    }

    public EtfProduct {
        isin = upper(isin);
        wkn = upper(wkn);
        ticker = upper(ticker);
        name = name == null ? "" : name.strip();
        provider = provider == null ? "" : provider.strip();
        index = index == null ? EtfIndexIdentity.unknown("") : index;
        ucits = ucits == null ? Ucits.UNKNOWN : ucits;
        distribution = distribution == null ? Distribution.UNKNOWN : distribution;
        hedging = hedging == null ? Hedging.UNKNOWN : hedging;
        hedgeCurrency = upper(hedgeCurrency);
        replication = replication == null ? Replication.UNKNOWN : replication;
        leverage = leverage == null ? Leverage.UNKNOWN : leverage;
        fundCurrency = upper(fundCurrency);
        instrument = instrument == null ? Optional.empty() : instrument;
        sources = sources == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(sources));
        provenance = provenance == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(provenance));
        if (isin.isEmpty() && wkn.isEmpty() && ticker.isEmpty()) {
            throw new IllegalArgumentException("An ETF needs an ISIN, a WKN or a ticker.");
        }
    }

    private static String upper(String value) {
        return value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
    }

    /** The strongest identifier: ISIN, then WKN, then the ticker of the listing market. */
    public String key() {
        return !isin.isEmpty() ? "ISIN:" + isin : !wkn.isEmpty() ? "WKN:" + wkn : "TICKER:" + ticker;
    }

    /** Best text for a broker search. */
    public String identifier() {
        return !isin.isEmpty() ? isin : !wkn.isEmpty() ? wkn : ticker;
    }

    /** Distribution and hedging in a few words, e.g. "thesaurierend · EUR-gesichert". */
    public String shareClass() {
        StringBuilder text = new StringBuilder(distribution == Distribution.UNKNOWN ? "Ausschüttung offen" : distribution.label());
        if (hedging == Hedging.HEDGED) text.append(" · ").append(hedgeCurrency.isEmpty() ? "währungsgesichert" : hedgeCurrency + "-gesichert");
        if (!fundCurrency.isEmpty()) text.append(" · ").append(fundCurrency);
        return text.toString();
    }

    /**
     * The same share class seen by another source: values this product does not know are taken
     * from the other, known values stay. Call it only for products with the same {@link #key()}.
     */
    public EtfProduct mergedWith(EtfProduct other) {
        Set<String> allSources = new LinkedHashSet<>(sources);
        allSources.addAll(other.sources);
        Map<String, String> origin = new LinkedHashMap<>(other.provenance);
        origin.putAll(provenance);
        return new EtfProduct(isin.isEmpty() ? other.isin : isin, wkn.isEmpty() ? other.wkn : wkn,
                ticker.isEmpty() ? other.ticker : ticker, name.isEmpty() ? other.name : name,
                provider.isEmpty() ? other.provider : provider, index.known() ? index : other.index,
                ucits == Ucits.UNKNOWN ? other.ucits : ucits,
                distribution == Distribution.UNKNOWN ? other.distribution : distribution,
                hedging == Hedging.UNKNOWN ? other.hedging : hedging, hedgeCurrency.isEmpty() ? other.hedgeCurrency : hedgeCurrency,
                replication == Replication.UNKNOWN ? other.replication : replication,
                leverage == Leverage.UNKNOWN ? other.leverage : leverage,
                fundCurrency.isEmpty() ? other.fundCurrency : fundCurrency,
                ongoingCharges == null ? other.ongoingCharges : ongoingCharges,
                fundVolume == null ? other.fundVolume : fundVolume,
                averageVolume == null ? other.averageVolume : averageVolume,
                instrument.isPresent() ? instrument : other.instrument, allSources, origin);
    }

    public EtfProduct withInstrument(Instrument found) {
        return new EtfProduct(isin.isEmpty() && found != null ? found.isin() : isin, wkn.isEmpty() && found != null ? found.wkn() : wkn,
                ticker, name, provider, index, ucits, distribution, hedging, hedgeCurrency, replication, leverage,
                fundCurrency, ongoingCharges, fundVolume, averageVolume, Optional.ofNullable(found), sources, provenance);
    }
}
