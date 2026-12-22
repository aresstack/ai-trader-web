package com.aresstack.aitrader.analysis.research.etf;

import com.aresstack.aitrader.application.research.etf.EtfSourcePort;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.domain.AccountId;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.ListingId;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.BreakEven;
import com.aresstack.aitrader.domain.trading.cost.EntrySizing;
import com.aresstack.aitrader.domain.trading.cost.Exposure;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.FeeRequest;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import com.aresstack.aitrader.domain.trading.cost.Holdings;
import com.aresstack.aitrader.domain.trading.cost.PlannedOrder;
import com.aresstack.aitrader.domain.trading.cost.PriceGrid;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.cost.SalePlan;
import com.aresstack.aitrader.domain.trading.cost.SalePlanRequest;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.data.AccountState;
import com.aresstack.aitrader.domain.trading.data.UnderlyingLink;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/** Synthetic funds, venues and tariffs for the ETF tests; none of the figures is a real condition. */
final class EtfTestSupport {
    static final String WORLD_ACC = "DEMO00000011";
    static final String WORLD_EX_USA = "DEMO00000029";
    static final Instant NOW = Instant.parse("2026-12-22T10:00:00Z");
    static final Listing TRADEGATE = new Listing(new ListingId("DEMO-TGT"), "DEMO-1", "TGT", "Tradegate", "EUR", BigDecimal.ONE);
    static final Listing XETRA = new Listing(new ListingId("DEMO-ETR"), "DEMO-1", "ETR", "Xetra", "EUR", BigDecimal.ONE);

    private EtfTestSupport() {
    }

    static Instrument instrument(String id, String isin, String wkn, String name) {
        return new Instrument(id, name, "TGT", "EUR", isin, wkn, BigDecimal.ONE, List.of("TGT", "ETR"), "", "Fonds");
    }

    /** A cost planning whose fee is the given function: stands in for the tariff of the cost package. */
    static CostPlanning costs(Function<FeeRequest, FeeQuote> fee) {
        return new CostPlanning() {
            @Override public FeeTariff tariff() { return FeeTariff.none(); }
            @Override public FeeQuote fee(FeeRequest request) { return fee.apply(request); }
            @Override public SalePlan planExit(SalePlanRequest request) { throw new UnsupportedOperationException(); }
            @Override public BreakEven breakEven(SalePlanRequest request, BigDecimal quantity, Money openCost) { throw new UnsupportedOperationException(); }
            @Override public EntrySizing sizeEntry(Listing listing, FeeRequest purchase, BigDecimal ask, Money budget, BigDecimal minimumQuantity,
                                                   BigDecimal quantityStep, SalePlanRequest exits) { throw new UnsupportedOperationException(); }
            @Override public Holdings holdings(AccountState account, String instrumentId) { throw new UnsupportedOperationException(); }
            @Override public Exposure check(PlannedOrder draft, AccountState account, List<UnderlyingLink> links, RiskLimits limits) { throw new UnsupportedOperationException(); }
            @Override public List<Finding> checkLimit(BigDecimal limit, PriceGrid grid) { return List.of(); }
        };
    }

    /** A complete fee: broker fee as given, no external costs. */
    static FeeQuote flat(String amount) {
        return new FeeQuote(FeeStatus.ESTIMATED, Optional.of(Money.eur(amount)), Optional.of(Money.eur("0")), "test", "TEST", List.of());
    }

    static FeeQuote fee(BigDecimal amount) {
        return new FeeQuote(FeeStatus.ESTIMATED, Optional.of(new Money(amount, "EUR")), Optional.of(Money.eur("0")), "test", "TEST", List.of());
    }

    /** Purchases free of charge from 1,000 EUR at Tradegate until the end of 2026, not for the depot model JUNIOR. */
    static EtfSpecial special() {
        return new EtfSpecial("demo-special", "Demo-ETF-Aktion", Set.of(WORLD_ACC), Set.of("TGT"), Set.of(OrderDraft.Side.BUY),
                EtfSpecial.Execution.SINGLE_ORDER, new BigDecimal("1000"), VolumeOperator.GTE, "EUR", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 12, 31), Set.of(), Set.of("JUNIOR"), FeeSchedule.free(), BigDecimal.ZERO, "Testbedingungen", NOW);
    }

    static EtfProduct product(String isin, String name) {
        return new EtfNames().read(isin, "", "", name, "Test");
    }

    static EtfSourcePort source(String name, Function<EtfProfile, List<EtfProduct>> rows) {
        return new EtfSourcePort() {
            @Override public String name() { return name; }
            @Override public EtfScreening.Access access() { return EtfScreening.Access.AUTOMATIC; }
            @Override public Result search(EtfProfile profile) { return new Result(rows.apply(profile), NOW, 0, ""); }
        };
    }

    static AccountId unused() {
        return null;
    }
}
