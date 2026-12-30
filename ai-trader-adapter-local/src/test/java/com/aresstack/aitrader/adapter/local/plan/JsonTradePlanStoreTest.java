package com.aresstack.aitrader.adapter.local.plan;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.plan.TradePlanStore;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.TradingContracts;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.RiskLimits;
import com.aresstack.aitrader.domain.trading.derivative.ProductType;
import com.aresstack.aitrader.domain.trading.derivative.ValuationProfile;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
import com.aresstack.aitrader.domain.trading.plan.PlanVersion;
import com.aresstack.aitrader.domain.trading.plan.ThesisState;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import com.aresstack.aitrader.domain.trading.strategy.StrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Plans survive a restart unchanged, with every version and every part of a version. */
class JsonTradePlanStoreTest {
    @TempDir Path directory;

    private static TradePlan fullPlan(String id) {
        StrategySpec entry = new StrategySpec(StrategyIds.S1_EVENT_REBOUND, 1, Map.of("dropPercent", new BigDecimal("2.5")),
                AggregationPeriod.FIFTEEN_MINUTES, StrategySpec.PriceKind.LAST);
        StrategySpec exit = new StrategySpec(StrategyIds.E4_ATR_TRAIL, 1, Map.of(), AggregationPeriod.ONE_DAY, StrategySpec.PriceKind.BID);
        PlanVersion first = new PlanVersion(1, TradingFixtures.NOW, "Plan eröffnet", TradingFixtures.thesis(), ThesisState.ACTIVE, "",
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), List.of(), null, TradingContracts.VERSION);
        PlanVersion second = new PlanVersion(2, TradingFixtures.NOW.plusSeconds(600), "Produkt gewählt", TradingFixtures.thesis(),
                ThesisState.ACTIVE, "Chart noch unter dem Referenzhoch", Optional.of(TradingFixtures.PRODUCT),
                Optional.of(TradingFixtures.discountCall()),
                Optional.of(new ValuationProfile(new BigDecimal("105"), 21, Money.eur("50"), Money.eur("2000"), Money.eur("400"), 14,
                        "demo", Set.of(ProductType.DISCOUNT_CALL))),
                Optional.of(entry), List.of(exit), new RiskLimits(Money.eur("2000"), Money.eur("2020"), null), TradingContracts.VERSION,
                Optional.of(new PlanLevels(new BigDecimal("100.50"), new BigDecimal("95"), new BigDecimal("111.50"), "EUR", "DEMO-A.X",
                        Money.eur("50"), new BigDecimal("400"))));
        return new TradePlan(new PlanId(id), Optional.of(TradingFixtures.UNDERLYING_ID), TradingFixtures.UNDERLYING, TradingMode.DEMO,
                TradePlan.OpenedFrom.NEWS, List.of(first, second));
    }

    @Test void aFullPlanReadsBackEqualAfterARestart() {
        TradePlan plan = fullPlan("DEMO-PLAN-1");
        PlanStorage.plans(directory).save(plan);
        TradePlanStore reopened = PlanStorage.plans(directory);
        assertEquals(List.of(plan), reopened.load());
        // The version key of the stored strategy is the one it was saved with.
        assertEquals(plan.current().entry().orElseThrow().parameterVersion(),
                reopened.load().get(0).current().entry().orElseThrow().parameterVersion());
    }

    /** Plans written before there were levels have none, and stay as they were. */
    @Test void aPlanFromBeforeTheLevelsReads() throws IOException {
        PlanStorage.plans(directory).save(fullPlan("DEMO-PLAN-1"));
        Path file = directory.resolve("plans.json");
        Files.writeString(file, Files.readString(file).replaceAll("(?s),\\s*\"levels\"\\s*:\\s*(null|\\{[^{}]*(\\{[^{}]*\\}[^{}]*)*\\})", ""));
        assertFalse(Files.readString(file).contains("levels"));
        TradePlan old = PlanStorage.plans(directory).load().get(0);
        assertEquals(Optional.empty(), old.current().levels());
        assertEquals(fullPlan("DEMO-PLAN-1").current().exits(), old.current().exits());
    }

    @Test void savingReplacesOnePlanAndKeepsTheOthers() {
        TradePlanStore store = PlanStorage.plans(directory);
        TradePlan first = fullPlan("DEMO-PLAN-1");
        TradePlan second = fullPlan("DEMO-PLAN-2");
        store.save(first);
        store.save(second);
        PlanVersion third = new PlanVersion(3, TradingFixtures.NOW.plusSeconds(1200), "Prognose gesenkt", TradingFixtures.thesis(),
                ThesisState.REFUTED, "", first.current().product(), first.current().productTerms(), first.current().profile(),
                first.current().entry(), first.current().exits(), first.current().limits(), TradingContracts.VERSION);
        store.save(first.with(third));
        List<TradePlan> loaded = PlanStorage.plans(directory).load();
        assertEquals(List.of(first.with(third), second), loaded);
        assertEquals(ThesisState.ACTIVE, loaded.get(0).version(2).orElseThrow().state(), "earlier versions stay as written");
        assertTrue(Files.exists(directory.resolve("plans.json.bak")));
    }

    @Test void anEntryThisVersionCannotReadIsKeptInTheFile() throws IOException {
        TradePlanStore store = PlanStorage.plans(directory);
        store.save(fullPlan("DEMO-PLAN-1"));
        Path file = directory.resolve("plans.json");
        // A plan from a later release: an unknown field is ignored, an unknown enum value is not readable.
        String text = Files.readString(file).replaceFirst("\\{\\s*\"id\"", "{ \"future\": true, \"id\"");
        String foreign = text.substring(text.indexOf("\"plans\""));
        foreign = foreign.substring(foreign.indexOf('{'), foreign.lastIndexOf(']')).replace("DEMO-PLAN-1", "DEMO-PLAN-X").replace("\"NEWS\"", "\"TELEPATHY\"");
        Files.writeString(file, text.substring(0, text.lastIndexOf(']')) + "," + foreign + "] } }");

        TradePlanStore reopened = PlanStorage.plans(directory);
        assertEquals(List.of("DEMO-PLAN-1"), reopened.load().stream().map(plan -> plan.id().value()).toList());
        reopened.save(fullPlan("DEMO-PLAN-2"));
        String after = Files.readString(file);
        assertTrue(after.contains("DEMO-PLAN-X") && after.contains("TELEPATHY"), "the unreadable plan is written back untouched");
        assertEquals(2, PlanStorage.plans(directory).load().size());
    }

    @Test void withoutADirectoryPlansLiveInMemory() {
        TradePlanStore store = PlanStorage.plans(null);
        store.save(fullPlan("DEMO-PLAN-1"));
        assertEquals(1, store.load().size());
    }
}
