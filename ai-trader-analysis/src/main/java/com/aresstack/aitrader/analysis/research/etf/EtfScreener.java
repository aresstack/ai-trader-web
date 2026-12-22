package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.research.etf.EtfScreening.SourceReport;
import com.aresstack.aitrader.domain.research.etf.EtfScreening.SourceStatus;
import com.aresstack.aitrader.domain.research.etf.EtfScreening.Tradability;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Runs a profile against every ETF source and puts the answers side by side. Sources are asked
 * one after the other and fail on their own: a source that throws is reported and the others
 * still deliver. When a source fails or comes back empty after it had rows for the same search,
 * its last valid rows stay and the report says so. Share classes are joined by ISIN; a product of
 * an external source is looked up at the broker by its ISIN or WKN to see whether it is tradable
 * there, and is never replaced by a similar one.
 */
public final class EtfScreener {
    /** Broker lookups per run for products of external sources; the rest stays unchecked. */
    static final int MAX_BROKER_LOOKUPS = 40;

    private final List<EtfSourcePort> sources;
    private final InstrumentSearchPort broker;
    private final Clock clock;
    private final Map<String, EtfSourcePort.Result> lastValid = new ConcurrentHashMap<>();

    /**
     * @param broker the broker's search for the tradability check of external products; {@code null} leaves them unchecked
     */
    public EtfScreener(List<EtfSourcePort> sources, InstrumentSearchPort broker, Clock clock) {
        this.sources = List.copyOf(sources);
        this.broker = broker;
        this.clock = clock;
    }

    public List<EtfSourcePort> sources() {
        return sources;
    }

    public EtfScreening run(EtfProfile profile) {
        Map<String, EtfProduct> products = new LinkedHashMap<>();
        List<SourceReport> reports = new ArrayList<>();
        for (EtfSourcePort source : sources) {
            if (!source.connected()) {
                reports.add(new SourceReport(source.name(), source.access(), SourceStatus.NOT_CONNECTED, 0, Optional.empty(), source.note()));
                continue;
            }
            String key = source.name() + "|" + profile.id() + "|" + profile.searchTerms() + "|" + profile.screenerQuery();
            EtfSourcePort.Result result;
            SourceStatus status = SourceStatus.CURRENT;
            String note;
            try {
                result = source.search(profile);
                note = result.note();
                EtfSourcePort.Result earlier = lastValid.get(key);
                if (result.products().isEmpty() && earlier != null && !earlier.products().isEmpty()) {
                    result = earlier;
                    status = SourceStatus.LAST_VALID;
                    note = "Quelle lieferte jetzt keine Zeilen; letzter gültiger Stand bleibt stehen.";
                } else if (!result.products().isEmpty()) {
                    lastValid.put(key, result);
                }
            } catch (RuntimeException failure) {
                String reason = failure.getMessage() == null || failure.getMessage().isBlank() ? failure.getClass().getSimpleName() : failure.getMessage();
                EtfSourcePort.Result earlier = lastValid.get(key);
                if (earlier == null) {
                    reports.add(new SourceReport(source.name(), source.access(), SourceStatus.FAILED, 0, Optional.empty(), reason));
                    continue;
                }
                result = earlier;
                status = SourceStatus.LAST_VALID;
                note = "Abruf fehlgeschlagen (" + reason + "); letzter gültiger Stand bleibt stehen.";
            }
            for (EtfProduct product : result.products()) products.merge(product.key(), product, EtfProduct::mergedWith);
            reports.add(new SourceReport(source.name(), source.access(), status, result.products().size(), Optional.of(result.asOf()), note));
        }

        List<EtfScreening.Row> rows = new ArrayList<>();
        int lookups = 0;
        for (EtfProduct product : products.values()) {
            Tradability tradability;
            EtfProduct shown = product;
            if (product.instrument().isPresent()) {
                tradability = Tradability.FOUND;
            } else if (broker == null || product.isin().isEmpty() && product.wkn().isEmpty() || lookups >= MAX_BROKER_LOOKUPS) {
                tradability = Tradability.UNCHECKED;
            } else {
                lookups++;
                Optional<Optional<Instrument>> answer = lookUp(product);
                if (answer.isEmpty()) {
                    tradability = Tradability.UNCHECKED;
                } else if (answer.get().isPresent()) {
                    tradability = Tradability.FOUND;
                    shown = product.withInstrument(answer.get().get());
                } else {
                    tradability = Tradability.NOT_FOUND;
                }
            }
            rows.add(new EtfScreening.Row(shown, EtfMatcher.match(shown, profile), tradability));
        }
        return new EtfScreening(profile, rows, reports, clock.instant());
    }

    /** Outer empty: the broker could not be asked. Inner empty: the broker does not list the product. */
    private Optional<Optional<Instrument>> lookUp(EtfProduct product) {
        try {
            for (Instrument instrument : broker.find(product.identifier()).instruments()) {
                boolean same = !product.isin().isEmpty() ? product.isin().equalsIgnoreCase(instrument.isin())
                        : product.wkn().equalsIgnoreCase(instrument.wkn());
                if (same) return Optional.of(Optional.of(instrument));
            }
            return Optional.of(Optional.empty());
        } catch (RuntimeException unavailable) {
            return Optional.empty();
        }
    }
}
