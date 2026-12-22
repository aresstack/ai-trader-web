package com.aresstack.aitrader.adapter.local.history;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.history.HistoryFixtures;
import com.aresstack.aitrader.application.trading.history.RunProgress;
import com.aresstack.aitrader.application.trading.history.RunStore;
import com.aresstack.aitrader.application.trading.history.TradeHistoryStore;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.Finding;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.ObservationId;
import com.aresstack.aitrader.domain.trading.PlanId;
import com.aresstack.aitrader.domain.trading.RunId;
import com.aresstack.aitrader.domain.trading.cost.FeeQuote;
import com.aresstack.aitrader.domain.trading.cost.OrderIntent;
import com.aresstack.aitrader.domain.trading.history.ImportSource;
import com.aresstack.aitrader.domain.trading.history.ImportedTrade;
import com.aresstack.aitrader.domain.trading.history.RunSpec;
import com.aresstack.aitrader.domain.trading.history.SimulatedTrade;
import com.aresstack.aitrader.domain.trading.history.SimulationRun;
import com.aresstack.aitrader.domain.trading.history.VirtualFill;
import com.aresstack.aitrader.domain.trading.strategy.Observation;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HistoryStorageTest {
    @TempDir Path directory;

    @Test void importedTradesAndAssignmentsSurviveARestartUnchanged() {
        TradeHistoryStore store = HistoryStorage.trades(directory);
        List<ImportedTrade> trades = new java.util.ArrayList<>(HistoryFixtures.referenceTrades());
        trades.add(HistoryFixtures.trade(HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "demo-file-2"), 9, TradingFixtures.PRODUCT,
                OrderDraft.Side.BUY, "1000", "2.02", HistoryFixtures.FIRST_BUY, LocalDateTime.of(2026, 2, 2, 9, 15, 30), "ORD-7", "3.90"));
        assertEquals(4, store.append(trades));
        store.assign("G-1", "PLAN-1");

        TradeHistoryStore restarted = HistoryStorage.trades(directory);

        assertEquals(trades, restarted.trades());
        assertEquals(Map.of("G-1", "PLAN-1"), restarted.assignments());
        // B09: the same rows again add nothing, before and after a restart.
        assertEquals(0, restarted.append(trades));
        assertEquals(4, HistoryStorage.trades(directory).trades().size());
    }

    @Test void amountsKeepEveryDigitAndTheirScale() {
        TradeHistoryStore store = HistoryStorage.trades(directory);
        ImportedTrade precise = HistoryFixtures.trade(HistoryFixtures.source(ImportSource.Kind.TURNOVER_OVERVIEW, "demo-file-3"), 2,
                TradingFixtures.PRODUCT, OrderDraft.Side.BUY, "3", "0.3333333333333333", HistoryFixtures.FIRST_BUY, null, "", "3.90");
        store.append(List.of(precise));

        ImportedTrade read = HistoryStorage.trades(directory).trades().get(0);

        assertEquals(new BigDecimal("0.3333333333333333"), read.price());
        assertEquals(new BigDecimal("3.90"), read.costs().orElseThrow().amount());
    }

    @Test void runsKeepTheirTradesAndProgressAcrossARestart() throws Exception {
        StrategySpec entry = new StrategySpec("s1-event-rebound", 1, Map.of("pullbackPercent", new BigDecimal("2.0")), AggregationPeriod.ONE_DAY, null);
        RunSpec spec = new RunSpec(RunSpec.Kind.LIVE_SHADOW, RunSpec.ResearchQuestion.TIMING, "plan=PLAN-1", "DEMO-A.XETRA", entry, List.of(entry),
                null, null, TradingFixtures.NOW, null, Money.eur("1000"), "buy-and-hold", new BigDecimal("0.10"), "demo-2026-01", "m1", null);
        SimulationRun run = new SimulationRun(new RunId("R-1"), spec, TradingFixtures.NOW, TradingFixtures.NOW, SimulationRun.State.RUNNING, null);
        ObservationId observationId = Observation.idFor(entry, "DEMO-A.XETRA", new PlanId("PLAN-1"), TradingFixtures.NOW, 0);
        VirtualFill buy = new VirtualFill("T0001-E1", OrderDraft.Side.BUY, OrderIntent.ENTRY, VirtualFill.Certainty.FILLED, new BigDecimal("9"),
                new BigDecimal("104.52"), TradingFixtures.NOW, FeeQuote.estimated(Money.eur("3.90"), "demo-2026-01", "buy-flat"), List.of());
        VirtualFill unproven = new VirtualFill("T0001-X1", OrderDraft.Side.SELL, OrderIntent.PROFIT_TARGET, VirtualFill.Certainty.INDETERMINATE,
                new BigDecimal("9"), null, null, FeeQuote.unknown("", "Tarif nicht geprüft."),
                List.of(Finding.warning(Finding.Codes.FILL_INDETERMINATE, "Kein Geldvolumen belegt.")));
        SimulatedTrade trade = new SimulatedTrade("T0001", Optional.of(observationId), Optional.of(new PlanId("PLAN-1")), SimulatedTrade.Outcome.OPEN,
                List.of(buy), List.of(unproven), null, null, Optional.of(Money.eur("52")), Optional.of(new BigDecimal("-6.73")),
                Optional.of(new BigDecimal("2.88")), null, List.of(Finding.info("PRICE_FROM_BAR", "Eröffnungskurs.")));
        Observation observation = new Observation(observationId, entry, "DEMO-A.XETRA", new PlanId("PLAN-1"), Observation.State.CONFIRMED,
                TradingFixtures.NOW, TradingFixtures.NOW, null, Map.of("referenceHigh", new BigDecimal("100.00")), List.of("Schluss über Vorhoch"));
        RunProgress progress = new RunProgress(TradingFixtures.NOW, new BigDecimal("55.42"), Map.of("entry", List.of(observation)),
                List.of(new RunProgress.PendingOrder("T0001", OrderDraft.Side.SELL, OrderIntent.PROFIT_TARGET, new BigDecimal("9"), new BigDecimal("110"),
                        TradingFixtures.NOW, observationId.value())), List.of(observationId.value()),
                List.of(Finding.info("NO_CAPITAL_SET", "Hinweis.")), new BigDecimal("-40.00"));
        RunStore store = HistoryStorage.runs(directory);

        store.save(run, List.of(trade), progress);

        RunStore restarted = HistoryStorage.runs(directory);
        assertEquals(List.of(run), restarted.runs());
        assertEquals(List.of(trade), restarted.trades(run.id()));
        assertEquals(Optional.of(progress), restarted.progress(run.id()));
        assertTrue(Files.readString(directory.resolve("runs.json")).contains("\"schema\" : 1"));
        // A second save of the run replaces it as a whole and keeps the backup of the state before.
        restarted.save(run, List.of());
        assertTrue(HistoryStorage.runs(directory).trades(run.id()).isEmpty());
        assertEquals(Optional.of(progress), HistoryStorage.runs(directory).progress(run.id()));
        assertTrue(Files.exists(directory.resolve("runs.json.bak")));
    }

    @Test void anUnknownRunHasNoTradesAndNoProgress() {
        RunStore store = HistoryStorage.runs(directory);
        assertTrue(store.trades(new RunId("R-none")).isEmpty());
        assertEquals(Optional.empty(), store.progress(new RunId("R-none")));
    }
}
