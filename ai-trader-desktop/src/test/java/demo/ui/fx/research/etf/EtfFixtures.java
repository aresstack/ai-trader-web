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

    static MarketDataSnapshot quote(Listing listing) {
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
        return new CostPlanning() {
            @Override public FeeTariff tariff() { return tariff; }
            @Override public FeeQuote fee(FeeRequest request) {
                return new FeeQuote(FeeStatus.ESTIMATED, Optional.of(Money.eur("12.40")), Optional.of(Money.eur("0")), "test", "test-flat", List.of());
            }
            @Override public SalePlan planExit(SalePlanRequest request) { throw new UnsupportedOperationException(); }
            @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) { throw new UnsupportedOperationException(); }
            @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                                   BigDecimal quantityStep, SalePlanRequest exits) { throw new UnsupportedOperationException(); }
            @Override public Holdings holdings(AccountState account, String instrumentId) { throw new UnsupportedOperationException(); }
            @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) { throw new UnsupportedOperationException(); }
            @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) { return List.of(); }
        };
    }

    static EtfWorkbench bench(Path folder, CostPlanning costs) {
        return new EtfWorkbench(new EtfFiles(folder), search(),
                instrument -> List.of(listing(instrument, "TGT", "Tradegate"), listing(instrument, "ETR", "Xetra")),
                EtfFixtures::quote, OrderCapabilitiesPort.unknown("nicht angebunden"), costs, new FinvizEtfTable(), Clock.fixed(NOW, ZoneOffset.UTC));
    }

    static OrderDraft.Side unused() {
        return null;
    }
}
