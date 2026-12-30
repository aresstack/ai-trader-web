package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.finviz.etf.FinvizEtfTable;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

/** Synthetic funds, venues, quotes and a synthetic tariff for the ETF screener's UI tests. */
final class EtfFixtures {
    static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    static final String WORLD_ACC = "DEMO00000011";
    static final Instrument WORLD = fund("DEMO-1", WORLD_ACC, "DEMO01", "Demo Core MSCI World UCITS ETF USD (Acc)");
    static final Instrument WORLD_DIST = fund("DEMO-2", "DEMO00000037", "DEMO03", "Demo MSCI World UCITS ETF USD (Dist)");
    static final Instrument EX_USA = fund("DEMO-3", "DEMO00000029", "DEMO02", "Demo MSCI World ex USA UCITS ETF 1C");
    static final Instrument ACWI = fund("DEMO-4", "DEMO00000094", "DEMO04", "Demo MSCI ACWI UCITS ETF USD (Acc)");
    static final Instrument SHARE = new Instrument("DEMO-9", "Demo World AG", "ETR", "EUR", "DEMO00000128", "DEMO09", BigDecimal.ONE, List.of("ETR"), "", "Aktie");

    private EtfFixtures() {
    }

    private static Instrument fund(String id, String isin, String wkn, String name) {
        return new Instrument(id, name, "TGT", "EUR", isin, wkn, BigDecimal.ONE, List.of("TGT", "ETR"), "", "Fonds");
    }

    static Listing listing(Instrument instrument, String exchange, String venue) {
        return new Listing(new ListingId(instrument.id() + "-" + exchange), instrument.id(), exchange, venue, "EUR", BigDecimal.ONE);
    }

    static InstrumentSearchPort search() {
        return query -> {
            String text = query.toLowerCase();
            return List.of(WORLD, WORLD_DIST, EX_USA, ACWI, SHARE).stream()
                    .filter(instrument -> instrument.name().toLowerCase().contains(text) || instrument.isin().equalsIgnoreCase(query)
                            || instrument.wkn().equalsIgnoreCase(query) || text.equals("msci world") && instrument == ACWI)
                    .toList();
        };
    }

    /** How often a quote was read; a test compares it before and after. */
    static final java.util.concurrent.atomic.AtomicInteger QUOTE_READINGS = new java.util.concurrent.atomic.AtomicInteger();

    static MarketDataSnapshot quote(Listing listing) {
        QUOTE_READINGS.incrementAndGet();
        boolean tradegate = listing.exchangeId().equals("TGT");
        BigDecimal bid = new BigDecimal(tradegate ? "99.90" : "99.86");
        BigDecimal ask = new BigDecimal(tradegate ? "100.00" : "100.02");
        return new MarketDataSnapshot(listing, "realtime", Optional.empty(), Optional.of(new MarketDataSnapshot.Quote(bid, null, NOW.minusSeconds(4))),
                Optional.of(new MarketDataSnapshot.Quote(ask, null, NOW.minusSeconds(4))), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), NOW);
    }

    /** Synthetic tariff: 12.40 EUR per order, confirmed. Not a real condition. */
    static CostPlanning costs() {
        FeeTariff tariff = new FeeTariff("test", ZoneId.of("Europe/Berlin"), List.of(new com.aresstack.aitrader.domain.trading.cost.FeeRule(
                "test-flat", "comdirect", "", "", "", "ETF", null, null, null, null, "EUR", null, null, null,
                com.aresstack.aitrader.domain.trading.cost.FeeSchedule.fixed("12.40"), BigDecimal.ZERO, null, "Testtarif", NOW)), "Testtarif", true);
        return com.aresstack.aitrader.application.trading.cost.TariffCostPlanning.on(tariff);
    }

    static EtfWorkbench bench(Path folder, CostPlanning costs) {
        return new EtfWorkbench(new EtfFiles(folder), search(),
                instrument -> List.of(listing(instrument, "TGT", "Tradegate"), listing(instrument, "ETR", "Xetra")),
                EtfFixtures::quote, OrderCapabilitiesPort.unknown("nicht angebunden"), costs, new FinvizEtfTable(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    /** A workbench whose broker answers the cost preview of every purchase with the given transaction costs. */
    static EtfWorkbench bench(Path folder, CostPlanning costs, String previewCosts) {
        com.aresstack.aitrader.application.port.OrderCostPort port = new com.aresstack.aitrader.application.port.OrderCostPort() {
            @Override public Optional<String> incompatibility(OrderDraft draft) { return Optional.empty(); }
            @Override public com.aresstack.aitrader.application.port.Subscription estimate(OrderDraft draft,
                    java.util.function.Consumer<com.aresstack.aitrader.domain.CostEstimate> onEstimate, java.util.function.Consumer<Throwable> onError) {
                onEstimate.accept(new com.aresstack.aitrader.domain.CostEstimate(draft, Optional.empty(), "EUR", "EUR", Optional.empty(),
                        List.of(new com.aresstack.aitrader.domain.CostEstimate.Item(com.aresstack.aitrader.domain.CostEstimate.Phase.TRANSACTION,
                                "Demo-Kosten", new BigDecimal(previewCosts), "EUR")), NOW));
                return () -> { };
            }
        };
        return new EtfWorkbench(new EtfFiles(folder), search(),
                instrument -> List.of(listing(instrument, "TGT", "Tradegate"), listing(instrument, "ETR", "Xetra")),
                EtfFixtures::quote, OrderCapabilitiesPort.unknown("nicht angebunden"), costs, new FinvizEtfTable(), Clock.fixed(NOW, ZoneOffset.UTC),
                () -> port);
    }

    /** A master data source with made-up facts for the two MSCI World share classes; it counts its readings. */
    static final class StatedFacts implements com.aresstack.aitrader.application.research.etf.EtfMasterDataPort {
        final java.util.concurrent.atomic.AtomicInteger readings = new java.util.concurrent.atomic.AtomicInteger();

        @Override public String name() { return "comdirect-Stammdaten"; }

        @Override public Batch read(List<String> isins) {
            readings.incrementAndGet();
            java.util.Map<String, com.aresstack.aitrader.domain.research.etf.EtfMasterFacts> facts = new java.util.LinkedHashMap<>();
            for (String isin : isins) {
                if (!isin.equals(WORLD_ACC) && !isin.equals(WORLD_DIST.isin())) continue;
                facts.put(isin, new com.aresstack.aitrader.domain.research.etf.EtfMasterFacts(isin, "", "Demo Asset Management", "MSCI World Index", null, null,
                        com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication.PHYSICAL, new BigDecimal(isin.equals(WORLD_ACC) ? "0.20" : "0.45"),
                        Money.of("71234500000", "USD"), "USD", "Irland", name(), "https://example.invalid/" + isin, NOW, java.util.Map.of()));
            }
            return new Batch(facts, java.util.Map.of());
        }
    }

    /** A workbench that reads master data by itself from the given source; the provider's own search is not connected. */
    static EtfWorkbench bench(Path folder, CostPlanning costs, com.aresstack.aitrader.application.research.etf.EtfMasterDataPort masterData) {
        EtfWebSources web = new EtfWebSources(folder, masterData, EtfWebSources.offline(folder, "nicht angebunden").search());
        return new EtfWorkbench(new EtfFiles(folder), search(),
                instrument -> List.of(listing(instrument, "TGT", "Tradegate"), listing(instrument, "ETR", "Xetra")),
                EtfFixtures::quote, OrderCapabilitiesPort.unknown("nicht angebunden"), costs, new FinvizEtfTable(), Clock.fixed(NOW, ZoneOffset.UTC),
                () -> com.aresstack.aitrader.application.port.OrderCostPort.unavailable("nicht angebunden"), web,
                com.aresstack.aitrader.application.currency.CurrencyRates.none());
    }

    static OrderDraft.Side unused() {
        return null;
    }
}
