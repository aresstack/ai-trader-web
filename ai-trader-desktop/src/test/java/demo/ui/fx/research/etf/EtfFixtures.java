package demo.ui.fx.research.etf;

import com.aresstack.aitrader.adapter.demo.app.DemoEtfs;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.OrderCapabilitiesPort;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.etf.EtfCatalog;
import com.aresstack.aitrader.application.research.etf.EtfMasterDataPort;
import com.aresstack.aitrader.application.research.history.DailyHistory;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.CostEstimate;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.MarketDataSnapshot;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfArea;
import com.aresstack.aitrader.domain.research.etf.EtfFund;
import com.aresstack.aitrader.domain.research.etf.EtfMasterFacts;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Distribution;
import com.aresstack.aitrader.domain.research.etf.EtfProduct.Replication;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import demo.ui.fx.research.screener.DemoMarkets;
import demo.ui.fx.research.screener.StockInstruments;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;

/** Invented funds, venues, quotes and an invented tariff for the tests of the ETF window. */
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

    static MarketDataSnapshot quote(Listing listing) {
        boolean tradegate = listing.exchangeId().equals("TGT");
        BigDecimal bid = new BigDecimal(tradegate ? "99.90" : "99.86");
        BigDecimal ask = new BigDecimal(tradegate ? "100.00" : "100.02");
        return new MarketDataSnapshot(listing, "realtime", Optional.empty(), Optional.of(new MarketDataSnapshot.Quote(bid, null, NOW.minusSeconds(4))),
                Optional.of(new MarketDataSnapshot.Quote(ask, null, NOW.minusSeconds(4))), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), NOW);
    }

    /** An invented tariff: 12.40 EUR for an order in an ETF. */
    static CostPlanning costs() {
        FeeTariff tariff = new FeeTariff("test", ZoneId.of("Europe/Berlin"), List.of(new FeeRule("test-flat", "comdirect", "", "", "", "ETF", null, null, null, null, "EUR",
                null, null, null, FeeSchedule.fixed("12.40"), BigDecimal.ZERO, null, "Testtarif", NOW)), "Testtarif", true);
        return TariffCostPlanning.on(tariff);
    }

    /** A broker that names the costs of every purchase and counts how often it is asked. */
    static final class Preview implements OrderCostPort {
        final AtomicInteger asked = new AtomicInteger();
        private final Function<OrderDraft, String> costs;

        Preview(Function<OrderDraft, String> costs) {
            this.costs = costs;
        }

        @Override public Optional<String> incompatibility(OrderDraft draft) {
            return Optional.empty();
        }

        @Override public Subscription estimate(OrderDraft draft, Consumer<CostEstimate> onEstimate, Consumer<Throwable> onError) {
            asked.incrementAndGet();
            onEstimate.accept(new CostEstimate(draft, Optional.empty(), "EUR", "EUR", Optional.empty(),
                    List.of(new CostEstimate.Item(CostEstimate.Phase.TRANSACTION, "Demo-Kosten", new BigDecimal(costs.apply(draft)), "EUR")), NOW));
            return () -> { };
        }
    }

    /** A source of figures for the two funds on the MSCI World; it counts its readings. */
    static final class StatedFacts implements EtfMasterDataPort {
        final AtomicInteger readings = new AtomicInteger();

        @Override public String name() {
            return "comdirect-Stammdaten";
        }

        @Override public Batch read(List<String> isins) {
            readings.incrementAndGet();
            Map<String, EtfMasterFacts> facts = new LinkedHashMap<>();
            for (String isin : isins) {
                if (!isin.equals(WORLD_ACC) && !isin.equals(WORLD_DIST.isin())) continue;
                facts.put(isin, new EtfMasterFacts(isin, "", "Demo Asset Management", "MSCI World Index", null, null, Replication.PHYSICAL,
                        new BigDecimal(isin.equals(WORLD_ACC) ? "0.20" : "0.45"), Money.of("71234500000", "USD"), "USD", "Irland", name(),
                        "https://example.invalid/" + isin, NOW, Map.of()));
            }
            return new Batch(facts, Map.of());
        }
    }

    static EtfWorkbench bench(Path folder, CostPlanning costs) {
        return bench(folder, costs, OrderCostPort.unavailable("nicht angebunden"), EtfWebSources.offline(folder, "nicht angebunden").masterData());
    }

    static EtfWorkbench bench(Path folder, CostPlanning costs, OrderCostPort preview, EtfMasterDataPort masterData) {
        return new EtfWorkbench(new EtfFiles(folder), search(), instrument -> List.of(listing(instrument, "TGT", "Tradegate"), listing(instrument, "ETR", "Xetra")),
                EtfFixtures::quote, OrderCapabilitiesPort.unknown("nicht angebunden"), costs, Clock.fixed(NOW, ZoneOffset.UTC), () -> preview,
                new EtfWebSources(folder, masterData, EtfWebSources.offline(folder, "nicht angebunden").search()), CurrencyRates.none());
    }

    /** What the window reads in the demo mode, around the invented markets. */
    static EtfDesk desk(DemoMarkets demo, Path folder) {
        return desk(demo, folder, DemoEtfs.catalog(), CurrencyRates.none());
    }

    /** The same with another list; what the broker's search knows does not depend on it. */
    static EtfDesk desk(DemoMarkets demo, Path folder, EtfCatalog catalog, CurrencyRates rates) {
        Clock clock = Clock.fixed(Instant.parse(DemoMarkets.EVENING), ZoneOffset.UTC);
        EtfWebSources web = new EtfWebSources(folder, DemoEtfs.masterData(clock), EtfWebSources.offline(folder, "nicht angebunden").search());
        EtfWorkbench bench = new EtfWorkbench(new EtfFiles(folder), demo.broker.instrumentSearchPort(), demo.overview::listings, demo.overview::marketData,
                OrderCapabilitiesPort.unknown("nicht angebunden"), costs(), clock, () -> OrderCostPort.unavailable("nicht angebunden"), web, rates);
        return new EtfDesk(bench, catalog, DemoEtfs.positions(), demo.desk(), demo.services.find(DailyHistory.class).orElseThrow(), () -> rates,
                isin -> StockInstruments.byIsin(demo.context, isin), () -> null, demo.worker);
    }

    static EtfFund listed(String isin, String name, String index, Distribution distribution) {
        return new EtfFund(isin, name, EtfArea.WORLD, index, distribution, Replication.PHYSICAL, new BigDecimal("0.2"), Money.eur("1000000000"), LocalDate.of(2026, 11, 30));
    }
}
