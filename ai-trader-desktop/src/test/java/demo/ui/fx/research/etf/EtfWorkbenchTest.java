package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
import com.aresstack.aitrader.application.port.OrderCostPort;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.research.etf.EtfMatch;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.research.etf.EtfScreening;
import com.aresstack.aitrader.domain.research.etf.EtfSpecial;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeSchedule;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static demo.ui.fx.research.etf.EtfFixtures.NOW;
import static demo.ui.fx.research.etf.EtfFixtures.WORLD_ACC;
import static demo.ui.fx.research.etf.EtfFixtures.bench;
import static demo.ui.fx.research.etf.EtfFixtures.costs;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the ETF window asks others for: the broker's search, the costs at each venue, and what survives a restart. */
class EtfWorkbenchTest {
    @Test void theSearchOfTheBrokerFindsFundsAndEveryVenueIsPriced(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, costs());
        EtfScreening screening = bench.quick().run(EtfProfile.msciWorld());
        assertEquals(2, screening.rows(EtfMatch.Grade.DIRECT).size(), "both share classes of the MSCI World");
        assertEquals(2, screening.rows(EtfMatch.Grade.ALTERNATIVE).size(), "ex USA and ACWI are something else");

        EtfProduct world = screening.row(WORLD_ACC).orElseThrow().product();
        List<EtfVariants.Variant> variants = bench.variants().load(world, bench.plan());
        assertEquals(List.of("Tradegate", "Xetra"), variants.stream().map(variant -> variant.listing().venue()).toList());
        var tradegate = variants.getFirst().costs().orElseThrow();
        assertEquals(0, new BigDecimal("19").compareTo(tradegate.quantity()), "2,000 EUR minus 12.40 EUR at 100.00");
        assertTrue(Money.eur("87.60").sameValue(tradegate.remainingBudget().orElseThrow()));
        assertEquals(2, tradegate.targets().size(), "10 and 50 EUR by default");
    }

    @Test void promotionsAndFiguresSurviveARestart(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, costs());
        bench.saveSpecial(new EtfSpecial("special-demo", "Demo-ETF-Aktion", Set.of(WORLD_ACC), Set.of("Tradegate"), Set.of(OrderDraft.Side.BUY),
                EtfSpecial.Execution.SINGLE_ORDER, new BigDecimal("1000"), VolumeOperator.GTE, "EUR", null, LocalDate.of(2026, 12, 31),
                Set.of(), Set.of(), FeeSchedule.free(), BigDecimal.ZERO, "Testbedingungen", NOW));
        bench.files().saveSettings(new EtfFiles.Settings("1.500,00", "EUR", List.of("25"), "comdirect", "STANDARD", "", "9,90"));

        EtfWorkbench restarted = bench(folder, costs());
        EtfVariants.Plan plan = restarted.plan();
        assertTrue(Money.eur("1500").sameValue(plan.budget()));
        assertEquals(List.of(new BigDecimal("25")), plan.profitTargets());
        assertNull(plan.manualPurchaseFee());
        assertTrue(Money.eur("9.90").sameValue(plan.manualSaleFee()));

        EtfProduct world = restarted.quick().run(EtfProfile.msciWorld()).row(WORLD_ACC).orElseThrow().product();
        var tradegate = restarted.variants().load(world, plan).getFirst().costs().orElseThrow();
        assertTrue(tradegate.purchasePromotion().applies(), "the promotion is applied to the purchase at Tradegate");
        assertEquals(0, new BigDecimal("15").compareTo(tradegate.quantity()));
        assertTrue(Money.eur("9.90").sameValue(tradegate.saleFeeNow().total().orElseThrow()), "the sale costs what the user entered");
        assertFalse(restarted.variants().load(world, plan).get(1).costs().orElseThrow().purchasePromotion().applies());

        restarted.removeSpecials(WORLD_ACC);
        assertTrue(bench(folder, costs()).files().specials().isEmpty());
    }

    @Test void theFileOfAnEarlierVersionIsStillRead(@TempDir Path folder) throws Exception {
        bench(folder, costs()).files().saveSettings(new EtfFiles.Settings("750", "EUR", List.of("25"), null, null, null, null));
        Path file = folder.resolve("etf-screener.json");
        String kept = Files.readString(file);
        assertTrue(kept.contains("\"specials\""), kept);
        Files.writeString(file, kept.replaceFirst("\"specials\"", "\"importedTable\" : \"Ticker\", \"specials\"").replaceFirst("\"budget\"", "\"profileId\" : \"acwi\", \"budget\""));
        assertEquals("750", bench(folder, costs()).files().settings().budget(), "what is not needed any more is left out");
    }

    @Test void typedNumbersAreReadTheGermanWay() {
        assertEquals(0, new BigDecimal("2000").compareTo(EtfText.number("2.000")));
        assertEquals(0, new BigDecimal("2000.5").compareTo(EtfText.number("2.000,50 €")));
        assertEquals(0, new BigDecimal("12.4").compareTo(EtfText.number("12.40")));
        assertNull(EtfText.number("abc"));
        assertNull(EtfText.number(" "));
        assertEquals("100,62", EtfText.price(new BigDecimal("100.62")));
        assertEquals("0,0125", EtfText.price(new BigDecimal("0.0125")));
        assertEquals("+0,72 %", EtfText.percent(new BigDecimal("0.72"), 2));
        assertEquals("48,2 Mrd. €", EtfText.size(Money.eur("48213000000")));
        assertEquals("920 Mio. €", EtfText.size(Money.eur("920000000")));
        assertEquals("0,125 %", EtfText.charges(new BigDecimal("0.125")));
        assertEquals("0,20 %", EtfText.charges(new BigDecimal("0.2")));
        assertEquals("–", EtfText.charges(null));
    }

    @Test void figuresAreReadOnceAndKeptForTheNextSession(@TempDir Path folder) {
        EtfFixtures.StatedFacts pages = new EtfFixtures.StatedFacts();
        EtfWorkbench bench = bench(folder, costs(), OrderCostPort.unavailable("nicht angebunden"), pages);
        assertTrue(bench.master().known(WORLD_ACC).isEmpty());
        assertTrue(bench.master().refresh(List.of(WORLD_ACC)).read() > 0);
        assertEquals(new BigDecimal("0.20"), bench.master().known(WORLD_ACC).orElseThrow().ongoingCharges());
        assertTrue(bench.master().due(List.of(WORLD_ACC)).isEmpty(), "not again within a week");
        assertEquals(1, pages.readings.get());

        EtfFixtures.StatedFacts later = new EtfFixtures.StatedFacts();
        EtfWorkbench restarted = bench(folder, costs(), OrderCostPort.unavailable("nicht angebunden"), later);
        assertEquals(0, new BigDecimal("0.20").compareTo(restarted.master().known(WORLD_ACC).orElseThrow().ongoingCharges()));
        assertEquals(0, later.readings.get());
    }
}
