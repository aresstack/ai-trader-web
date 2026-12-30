package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.currency.CurrencyRates;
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
    private final EtfMasterData master;
    private final CurrencyRates rates;

    /**
     * @param broker the broker's search for the tradability check of external products; {@code null} leaves them unchecked
     */
    public EtfScreener(List<EtfSourcePort> sources, InstrumentSearchPort broker, Clock clock) {
        this(sources, broker, clock, null);
    }

    /**
     * @param master stated master data of the share classes; kept facts complete every run at once,
     *               {@link #complete} reads the missing ones. {@code null} leaves products as their sources state them
     */
    public EtfScreener(List<EtfSourcePort> sources, InstrumentSearchPort broker, Clock clock, EtfMasterData master) {
        this(sources, broker, clock, master, CurrencyRates.none());
    }

    /** @param rates compare a fund volume in dollars with a minimum in euros */
    public EtfScreener(List<EtfSourcePort> sources, InstrumentSearchPort broker, Clock clock, EtfMasterData master, CurrencyRates rates) {
        this.sources = List.copyOf(sources);
        this.broker = broker;
        this.clock = clock;
        this.master = master;
        this.rates = rates;
    }

    /** Whether {@link #complete} would read master data for this screening now. */
    public boolean incomplete(EtfScreening screening) {
        return master != null && master.port().available() && !master.due(isins(screening)).isEmpty();
    }

    /**
     * Read the missing master data of the screening's share classes and judge every row again with
     * them. Blocks while the source is read. The hits and their order stay; only stated values,
     * their provenance and the grade change. A failing source leaves the screening as it was and is reported.
     */
    public EtfScreening complete(EtfScreening screening) {
        if (master == null) return screening;
        List<String> isins = isins(screening);
        List<SourceReport> reports = new ArrayList<>(screening.sources());
        reports.removeIf(report -> report.source().equals(master.port().name()));
        if (!master.port().available()) {
            reports.add(masterReport(isins, SourceStatus.NOT_CONNECTED, master.port().note()));
            return rejudged(screening, reports);
        }
        EtfMasterData.Outcome outcome = master.refresh(isins);
        String note = "";
        if (!outcome.failed().isEmpty()) {
            Map.Entry<String, String> first = outcome.failed().entrySet().iterator().next();
            note = outcome.failed().size() + " nicht gelesen (" + first.getKey() + ": " + first.getValue() + ")";
        }
        if (outcome.deferred() > 0) note = (note.isEmpty() ? "" : note + "; ") + outcome.deferred() + " folgen mit dem nächsten Lauf";
        boolean nothing = outcome.read() == 0 && !outcome.failed().isEmpty();
        SourceStatus status = !nothing ? SourceStatus.CURRENT : master.newest(isins).isPresent() ? SourceStatus.LAST_VALID : SourceStatus.FAILED;
        reports.add(masterReport(isins, status, note));
        return rejudged(screening, reports);
    }

    private SourceReport masterReport(List<String> isins, SourceStatus status, String note) {
        int known = (int) isins.stream().filter(isin -> master.known(isin).isPresent()).count();
        return new SourceReport(master.port().name(), EtfScreening.Access.AUTOMATIC, status, known, master.newest(isins), note);
    }

    private EtfScreening rejudged(EtfScreening screening, List<SourceReport> reports) {
        List<EtfScreening.Row> rows = new ArrayList<>();
        for (EtfScreening.Row row : screening.rows()) {
            EtfProduct product = master.apply(row.product());
            rows.add(new EtfScreening.Row(product, EtfMatcher.match(product, screening.profile(), rates), row.tradability()));
        }
        return new EtfScreening(screening.profile(), rows, reports, clock.instant());
    }

    private static List<String> isins(EtfScreening screening) {
        return screening.rows().stream().map(row -> row.product().isin()).filter(isin -> !isin.isEmpty()).distinct().toList();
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
            // Master data kept from earlier readings completes the row at once.
            if (master != null) shown = master.apply(shown);
            rows.add(new EtfScreening.Row(shown, EtfMatcher.match(shown, profile, rates), tradability));
        }
        if (master != null) {
            List<String> isins = rows.stream().map(row -> row.product().isin()).filter(isin -> !isin.isEmpty()).distinct().toList();
            if (master.newest(isins).isPresent() || !master.port().available()) {
                reports.add(masterReport(isins, master.port().available() ? SourceStatus.CURRENT : SourceStatus.NOT_CONNECTED,
                        master.port().available() ? "" : master.port().note()));
            }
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
