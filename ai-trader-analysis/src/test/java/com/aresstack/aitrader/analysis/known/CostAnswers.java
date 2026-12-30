package com.aresstack.aitrader.analysis.known;

import com.aresstack.aitrader.analysis.TestRates;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.FifoLots;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** What the cost planning of the program answers. */
final class CostAnswers {
    static final Map<String, Function<KnownCase, Map<String, ? extends Number>>> ALL =
            Map.of("fee", CostAnswers::fee, "size", CostAnswers::size, "breakEven", CostAnswers::breakEven, "exit", CostAnswers::exit);

    static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    static final Instant NOW = Instant.parse("2026-03-02T15:30:00Z");
    static final Clock CLOCK = Clock.fixed(NOW, ZONE);

    private CostAnswers() {
    }

    /** Dollars per euro of the case, the same on every day. */
    static CurrencyRates rates(KnownCase known) {
        return known.has("dollarsPerEuro") ? TestRates.constant(CLOCK, "USD", known.real("dollarsPerEuro")) : CurrencyRates.none();
    }

    static Listing listing(String currency) {
        return new Listing(new ListingId("DEMO-1.DEMO-X"), "DEMO-1", "DEMO-X", "Demobörse", currency, BigDecimal.ONE);
    }

    private static String currency(KnownCase known) {
        return known.has("dollarsPerEuro") ? "USD" : "EUR";
    }

    private static CostPlanning planning(KnownCase known) {
        List<FeeRule> rules = new ArrayList<>();
        rules.add(rule("usual", null, null, new FeeSchedule(known.number("fixed"), known.number("percent"), known.number("minimum"),
                known.number("maximum")), known.has("venue") ? known.number("venue") : BigDecimal.ZERO));
        if (known.has("freeFrom")) rules.add(rule("free", OrderDraft.Side.SELL, known.number("freeFrom"), FeeSchedule.free(), BigDecimal.ZERO));
        FeeTariff tariff = new FeeTariff("known", ZONE, rules, "Test", true);
        return new TariffCostPlanning(() -> tariff, rates(known));
    }

    private static FeeRule rule(String id, OrderDraft.Side side, BigDecimal from, FeeSchedule schedule, BigDecimal venue) {
        return new FeeRule(id, "", "", "", "", "", side, null, LocalDate.of(2026, 1, 1), null, "EUR", from,
                from == null ? null : VolumeOperator.GTE, FeeRule.Basis.ORDER_VOLUME, schedule, venue, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "Test", NOW);
    }

    private static FeeRequest purchase(BigDecimal volume, String currency) {
        return new FeeRequest("", "", "DEMO-X", "", "", OrderDraft.Side.BUY, OrderDraft.Type.LIMIT, BigDecimal.ONE, new Money(volume, currency), NOW, 1);
    }

    private static Map<String, BigDecimal> fee(KnownCase known) {
        return Map.of("fee", planning(known).fee(purchase(known.number("volume"), currency(known))).total().orElseThrow().amount());
    }

    private static Map<String, BigDecimal> size(KnownCase known) {
        EntrySizing sized = planning(known).sizeEntry(listing(currency(known)), purchase(BigDecimal.ONE, "EUR"), known.number("ask"),
                new Money(known.number("budget"), "EUR"), null, null, null);
        return Map.of("pieces", sized.maxQuantity(), "volume", sized.purchaseVolume().amount(), "fee", sized.purchaseFee().total().orElseThrow().amount());
    }

    private static Map<String, BigDecimal> breakEven(KnownCase known) {
        CostPlanning costs = planning(known);
        BigDecimal volume = known.number("pieces").multiply(known.number("bought"));
        BigDecimal cost = volume.add(costs.fee(purchase(volume, "EUR")).total().orElseThrow().amount());
        SalePlanRequest request = request(List.of(), List.of(), null, PriceGrid.uniform(known.text("tick")));
        BreakEven found = costs.breakEven(request, known.number("pieces"), new Money(cost, "EUR"));
        return Map.of("price", found.price().orElseThrow(), "surplus", found.surplus().orElseThrow().amount());
    }

    private static Map<String, BigDecimal> exit(KnownCase known) {
        List<FifoLots.Lot> lots = known.entries("lots").stream()
                .map(lot -> new FifoLots.Lot(lot[0], NOW, new BigDecimal(lot[0]), new BigDecimal(lot[1]))).toList();
        List<SalePlanRequest.Leg> sales = known.entries("sales").stream()
                .map(sale -> new SalePlanRequest.Leg(new BigDecimal(sale[0]), new BigDecimal(sale[1]), null)).toList();
        SalePlan plan = planning(known).planExit(request(lots, sales, known.number("bid"), PriceGrid.uniform("0.01")));
        return Map.of("first", plan.legs().get(0).netResult().orElseThrow().amount(), "second", plan.legs().get(1).netResult().orElseThrow().amount(),
                "total", plan.totalNet().orElseThrow().amount(), "restAtBid", plan.remainderAtBid().orElseThrow().amount());
    }

    private static SalePlanRequest request(List<FifoLots.Lot> lots, List<SalePlanRequest.Leg> sales, BigDecimal bid, PriceGrid grid) {
        return new SalePlanRequest(listing("EUR"), "", "", lots, List.of(), sales, null,
                bid == null ? null : Sourced.of(bid, NOW, "Test", DataQuality.FIXTURE), null, null, null, null, null, grid, NOW);
    }
}
