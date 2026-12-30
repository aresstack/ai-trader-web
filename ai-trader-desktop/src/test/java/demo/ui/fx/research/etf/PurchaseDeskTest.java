package demo.ui.fx.research.etf;

import com.aresstack.aitrader.analysis.research.etf.EtfVariants.Variant;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.cost.TariffCostPlanning;
import com.aresstack.aitrader.domain.research.etf.EtfCostComparison;
import com.aresstack.aitrader.domain.research.etf.EtfProduct;
import com.aresstack.aitrader.domain.research.etf.EtfProfile;
import com.aresstack.aitrader.domain.trading.Money;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import com.aresstack.aitrader.domain.trading.cost.FeeTariff;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

import static demo.ui.fx.research.etf.EtfFixtures.WORLD_ACC;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What a purchase costs at each venue, with a tariff and without one. */
class PurchaseDeskTest {
    /** A tariff that says nothing about funds. */
    private static CostPlanning nothing() {
        return TariffCostPlanning.on(new FeeTariff("empty", ZoneId.of("Europe/Berlin"), List.of(), "Testtarif", true));
    }

    private final EtfFixtures.Preview broker = new EtfFixtures.Preview(draft -> draft.listing().exchangeId().equals("TGT") ? "9.90" : "12.40");

    private static EtfProduct world(EtfWorkbench bench) {
        return bench.quick().run(EtfProfile.msciWorld()).row(WORLD_ACC).orElseThrow().product();
    }

    private static EtfWorkbench bench(Path folder, CostPlanning costs, EtfFixtures.Preview broker) {
        return EtfFixtures.bench(folder, costs, broker, EtfWebSources.offline(folder, "nicht angebunden").masterData());
    }

    private static Money costs(Variant row) {
        return row.costs().orElseThrow().purchaseFee().total().orElseThrow();
    }

    @Test void withATariffTheBrokerIsNotAsked(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, EtfFixtures.costs(), broker);
        List<List<Variant>> told = new ArrayList<>();
        new PurchaseDesk(bench).read(world(bench), bench.plan(), told::add, () -> true);
        assertEquals(1, told.size());
        assertEquals(0, broker.asked.get());
        assertEquals(List.of("12.40", "12.40"), told.getFirst().stream().map(row -> costs(row).amount().toPlainString()).toList());
        assertFalse(PurchaseDesk.previewed(told.getFirst().getFirst().costs().orElseThrow()));
    }

    @Test void withoutATariffTheBrokersPreviewSaysWhatEachVenueCosts(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, nothing(), broker);
        PurchaseDesk desk = new PurchaseDesk(bench);
        List<List<Variant>> told = new ArrayList<>();
        desk.read(world(bench), bench.plan(), told::add, () -> true);

        assertEquals(FeeStatus.UNKNOWN, told.getFirst().getFirst().costs().orElseThrow().purchaseFee().status(), "the quotes are there before the costs");
        List<Variant> rows = told.getLast();
        assertEquals(List.of("9.90", "12.40"), rows.stream().map(row -> costs(row).amount().toPlainString()).toList());
        EtfCostComparison tradegate = rows.getFirst().costs().orElseThrow();
        assertTrue(PurchaseDesk.previewed(tradegate));
        assertEquals(0, new BigDecimal("19").compareTo(tradegate.quantity()), "with the costs one piece less fits the amount");
        assertEquals("Tradegate", PurchaseDesk.best(rows).listing().venue());

        int asked = broker.asked.get();
        desk.read(world(bench), bench.plan(), told::add, () -> true);
        assertEquals(asked, broker.asked.get(), "the same order costs the same");
        assertEquals("9.90", costs(told.getLast().getFirst()).amount().toPlainString());
    }

    @Test void whenNobodyWaitsAnyMoreTheBrokerIsLeftInPeace(@TempDir Path folder) {
        EtfWorkbench bench = bench(folder, nothing(), broker);
        List<List<Variant>> told = new ArrayList<>();
        new PurchaseDesk(bench).read(world(bench), bench.plan(), told::add, () -> false);
        assertEquals(1, told.size());
        assertEquals(0, broker.asked.get());
    }
}
