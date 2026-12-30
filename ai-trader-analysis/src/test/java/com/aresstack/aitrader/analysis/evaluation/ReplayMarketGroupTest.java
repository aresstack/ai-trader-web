package com.aresstack.aitrader.analysis.evaluation;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.data.DemoMarket;
import com.aresstack.aitrader.application.currency.CurrencyRates;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.derivative.DerivativeAnalysis;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeRule;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** What a run asks the tariff: the product group it uses for shares, and a day it knows. */
class ReplayMarketGroupTest {
    @Test void theDemoShareIsPricedAsAShare() {
        assertEquals(TradingFixtures.SHARE_GROUP, ReplayMarket.masterGroup(DemoMarket.UNDERLYING.type()));
    }

    @Test void anUnknownKindStaysAsTheMasterDataNamesIt() {
        assertEquals("Fonds", ReplayMarket.masterGroup("Fonds"));
        assertEquals("", ReplayMarket.masterGroup(null));
    }

    @Test void aDayBeforeThePriceListBeganIsPricedAsToday() {
        LocalDate began = LocalDate.of(2026, 7, 15);
        FeeTariff list = new FeeTariff("list", TradingFixtures.ZONE, List.of(rule("before", LocalDate.of(2026, 1, 1), began.minusDays(1), "7"),
                rule("now", began, null, "5")), "", true);
        Clock now = Clock.fixed(Instant.parse("2026-12-30T12:00:00Z"), TradingFixtures.ZONE);
        CostPlanning costs = CostModule.create(TradingEnvironment.forTest(TradingMode.DEMO, now), () -> list);
        ReplayMarket market = new ReplayMarket(new TestMarket(), costs, DerivativeAnalysis.unavailable("test"), CurrencyRates.none(), now);
        assertEquals(Optional.of(Money.eur("5.00")), fee(market, "2026-09-01T10:00:00Z"));
        assertEquals(Optional.of(Money.eur("7.00")), fee(market, "2026-03-02T10:00:00Z"), "a price the list names for the day itself counts");
        assertEquals(Optional.of(Money.eur("5.00")), fee(market, "2019-03-01T10:00:00Z"), "nobody knows what it cost then");
    }

    private static Optional<Money> fee(ReplayMarket market, String at) {
        return market.fee(TradingFixtures.UNDERLYING_LISTING, OrderDraft.Side.BUY, true, BigDecimal.TEN, BigDecimal.TEN, Instant.parse(at)).total();
    }

    private static FeeRule rule(String id, LocalDate from, LocalDate to, String euros) {
        return new FeeRule(id, "", "", "", "", "", null, null, from, to, "EUR", null, null, FeeRule.Basis.ORDER_VOLUME, FeeSchedule.fixed(euros),
                BigDecimal.ZERO, FeeRule.PartialFillPolicy.ONCE_PER_ORDER, "", null);
    }
}
