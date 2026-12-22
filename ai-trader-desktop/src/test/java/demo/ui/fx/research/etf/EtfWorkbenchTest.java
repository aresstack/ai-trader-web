package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfVariants;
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
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static demo.ui.fx.research.etf.EtfFixtures.*;
import static org.junit.jupiter.api.Assertions.*;

/** The screener behind its window: profile run, cost comparison per venue and what survives a restart. */
class EtfWorkbenchTest {
    @Test void theFirstProfileSeparatesHitsAndPricesEveryVenue(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, costs());
        assertEquals(List.of("MSCI World"), bench.profiles().stream().map(EtfProfile::name).toList());

        EtfScreening screening = bench.screener().run(bench.profiles().get(0));

        assertEquals(2, screening.rows(EtfMatch.Grade.DIRECT).size(), "both share classes of the MSCI World");
        assertEquals(2, screening.rows(EtfMatch.Grade.ALTERNATIVE).size(), "ex USA and ACWI are shown apart");
        assertEquals(EtfScreening.SourceStatus.NOT_CONNECTED, screening.sources().stream().filter(report -> report.source().equals("Finviz")).findFirst().orElseThrow().status(), "no table imported yet");

        EtfProduct world = screening.row(WORLD_ACC).orElseThrow().product();
        List<EtfVariants.Variant> variants = bench.variants().load(world, bench.plan());
        assertEquals(List.of("Tradegate", "Xetra"), variants.stream().map(variant -> variant.listing().venue()).toList());
        var tradegate = variants.get(0).costs().orElseThrow();
        assertEquals(0, new BigDecimal("19").compareTo(tradegate.quantity()), "2,000 EUR minus 12.40 EUR at 100.00");
        assertTrue(Money.eur("87.60").sameValue(tradegate.remainingBudget().orElseThrow()));
        assertEquals(2, tradegate.targets().size(), "10 and 50 EUR by default");
    }

    @Test void promotionsProfilesPlanAndImportedTableSurviveARestart(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, costs());
        bench.saveSpecial(new EtfSpecial("special-demo", "Demo-ETF-Aktion", Set.of(WORLD_ACC), Set.of("Tradegate"), Set.of(OrderDraft.Side.BUY),
                EtfSpecial.Execution.SINGLE_ORDER, new BigDecimal("1000"), VolumeOperator.GTE, "EUR", null, LocalDate.of(2026, 12, 31),
                Set.of(), Set.of(), FeeSchedule.free(), BigDecimal.ZERO, "Testbedingungen", NOW));
        bench.saveProfile(new EtfProfile("acwi", "MSCI ACWI", "MSCI_ACWI", List.of(), List.of("MSCI ACWI"), "", null));
        bench.files().saveSettings(new EtfFiles.Settings("1.500,00", "EUR", List.of("25"), "comdirect", "STANDARD", "", "9,90", "acwi"));
        assertEquals(2, bench.importTable("Ticker\tName\tExpense\nDWLD\tDemo MSCI World ETF\t0.24%\nDGLD\tDemo Gold ETF\t0.40%\n"));
        assertThrows(IllegalArgumentException.class, () -> bench.importTable("Ticker\tName\n"), "an empty table does not replace the last valid one");

        EtfWorkbench restarted = bench(folder, costs());

        assertEquals(List.of("MSCI World", "MSCI ACWI"), restarted.profiles().stream().map(EtfProfile::name).toList());
        EtfVariants.Plan plan = restarted.plan();
        assertTrue(Money.eur("1500").sameValue(plan.budget()));
        assertEquals(List.of(new BigDecimal("25")), plan.profitTargets());
        assertNull(plan.manualPurchaseFee());
        assertTrue(Money.eur("9.90").sameValue(plan.manualSaleFee()));

        EtfScreening screening = restarted.screener().run(EtfProfile.msciWorld());
        assertEquals(EtfScreening.SourceStatus.CURRENT, screening.sources().stream().filter(report -> report.source().equals("Finviz")).findFirst().orElseThrow().status(), "the imported table is back");
        EtfScreening.Row us = screening.rows().stream().filter(row -> row.product().ticker().equals("DWLD")).findFirst().orElseThrow();
        assertEquals(EtfMatch.Grade.UNVERIFIED, us.match().grade(), "a fund whose UCITS status no source states is no direct hit");
        assertEquals(EtfScreening.Tradability.UNCHECKED, us.tradability(), "a ticker alone is not looked up at the broker");
        assertEquals(new BigDecimal("0.24"), us.product().ongoingCharges());

        EtfProduct world = screening.row(WORLD_ACC).orElseThrow().product();
        var tradegate = restarted.variants().load(world, plan).get(0).costs().orElseThrow();
        assertTrue(tradegate.purchasePromotion().applies(), "the stored promotion is applied to the purchase at Tradegate");
        assertEquals(0, new BigDecimal("15").compareTo(tradegate.quantity()));
        assertTrue(Money.eur("9.90").sameValue(tradegate.saleFeeNow().total().orElseThrow()), "the sale uses the figure the user entered");
        var xetra = restarted.variants().load(world, plan).get(1).costs().orElseThrow();
        assertFalse(xetra.purchasePromotion().applies());

        restarted.removeSpecials(WORLD_ACC);
        assertTrue(bench(folder, costs()).files().specials().isEmpty());
    }

    @Test void typedNumbersAreReadTheGermanWay() {
        assertEquals(0, new BigDecimal("2000").compareTo(EtfText.number("2.000")));
        assertEquals(0, new BigDecimal("2000.5").compareTo(EtfText.number("2.000,50 €")));
        assertEquals(0, new BigDecimal("12.4").compareTo(EtfText.number("12.40")));
        assertNull(EtfText.number("abc"));
        assertNull(EtfText.number(" "));
        assertEquals("100,62", EtfText.price(new BigDecimal("100.62")));
        assertEquals("0,0125", EtfText.price(new BigDecimal("0.0125")));
        assertEquals("+0,72 %", EtfText.percent(new BigDecimal("0.72")));
    }

    @Test void masterDataIsReadOnceKeptOnDiskAndCompletesTheNextSessionAtOnce(@TempDir Path folder) {
        EtfFixtures.StatedFacts pages = new EtfFixtures.StatedFacts();
        EtfWorkbench bench = EtfFixtures.bench(folder, EtfFixtures.costs(), pages);
        EtfScreening first = bench.screener().run(bench.profiles().get(0));
        assertTrue(first.rows().stream().allMatch(row -> row.product().ongoingCharges() == null), "the broker's search states no charges");
        assertTrue(bench.screener().incomplete(first));

        EtfScreening completed = bench.screener().complete(first);

        EtfScreening.Row world = completed.rows().stream().filter(row -> row.product().isin().equals(EtfFixtures.WORLD_ACC)).findFirst().orElseThrow();
        assertEquals(new BigDecimal("0.20"), world.product().ongoingCharges());
        assertEquals("comdirect-Stammdaten", world.product().provenance().get("laufende Kosten"));
        assertEquals(1, pages.readings.get());
        assertTrue(java.nio.file.Files.exists(folder.resolve("etf-master-data.json")));

        EtfFixtures.StatedFacts later = new EtfFixtures.StatedFacts();
        EtfWorkbench restarted = EtfFixtures.bench(folder, EtfFixtures.costs(), later);
        EtfScreening again = restarted.screener().run(restarted.profiles().get(0));
        assertEquals(0, new BigDecimal("0.20").compareTo(again.rows().stream().filter(row -> row.product().isin().equals(EtfFixtures.WORLD_ACC)).findFirst()
                .orElseThrow().product().ongoingCharges()), "kept facts complete the hits without a reading");
        restarted.screener().complete(again);
        assertTrue(later.readings.get() <= 1, "only share classes without kept facts are asked");
    }
}
