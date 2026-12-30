package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.plan.PlanDraft;
import com.aresstack.aitrader.application.trading.plan.PlanEditor;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.trader.TraderProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.strategy.StrategySpec;
import com.aresstack.aitrader.domain.trading.strategy.TypicalTrade;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What was entered into a plan and not saved survives a restart word for word, the chosen product and its terms included. */
class PlanEntriesKeptTest {
    @TempDir Path home;

    @Test void everythingEnteredComesBackFromTheFile() {
        Path file = home.resolve("plan-drafts.json");
        StrategySpec rule = new StrategySpec("k1-ema-cross", 1, Map.of("fast", new BigDecimal("12"), "slow", new BigDecimal("26")), AggregationPeriod.ONE_DAY, StrategySpec.PriceKind.LAST);
        PlanEditor.Entries entered = new PlanEditor.Entries(3, "Erholt sich nach dem „Kursrutsch“", "Demo-Agentur", TradingFixtures.NOW, 20, new BigDecimal("100.5"), null,
                new BigDecimal("121"), Money.eur("80"), new BigDecimal("40"), TraderProfile.Product.WARRANT, TradingFixtures.PRODUCT, TradingFixtures.discountCall(), rule, List.of(rule), new TypicalTrade(7, 12, 0.061, 0.038),
                new PlanDraft.Reasoning("Zu stark gefallen", "Aufträge unverändert", "Prognose gesenkt", List.of("Konjunktur", "Zinsen"), "Seitwärts", ""));
        new WindowMemory(file, null).keep("plan:PLAN-1", entered);
        PlanEditor.Entries back = new WindowMemory(file, null).read("plan:PLAN-1", PlanEditor.Entries.class).orElseThrow();
        assertEquals(words(entered), words(back));
        assertTrue(entered.risk().sameValue(back.risk()));
        for (List<BigDecimal> pair : List.of(List.of(entered.entry(), back.entry()), List.of(entered.target(), back.target()), List.of(entered.pieces(), back.pieces()),
                List.of(entered.entryRule().parameters().get("fast"), back.entryRule().parameters().get("fast")))) {
            assertEquals(0, pair.get(0).compareTo(pair.get(1)), pair.toString());
        }
        assertEquals(entered.terms().valuationDate(), back.terms().valuationDate());
        assertEquals(0, entered.terms().strike().compareTo(back.terms().strike()));

        // Entries that decide nothing keep saying so.
        PlanEditor.Entries little = new PlanEditor.Entries(0, "Nur ein Satz", null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
        new WindowMemory(file, null).keep("new:demo", little);
        assertEquals(little, new WindowMemory(file, null).read("new:demo", PlanEditor.Entries.class).orElseThrow());

        new WindowMemory(file, null).keep("plan:PLAN-1", null);
        assertTrue(new WindowMemory(file, null).read("plan:PLAN-1", PlanEditor.Entries.class).isEmpty());
    }

    /** Everything that is no number. */
    private static List<Object> words(PlanEditor.Entries entries) {
        return List.of(entries.version(), entries.idea(), entries.source(), entries.publishedAt(), entries.holdingDays(), Optional.ofNullable(entries.stop()), entries.kind(),
                entries.product(), entries.terms().product(), entries.terms().type(), entries.terms().issuer(), entries.entryRule().strategyId(), entries.exitRules().size(), entries.usual(),
                entries.reasoning());
    }
}
