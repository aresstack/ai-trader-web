package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import demo.ui.fx.Theme;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.trading.FxHarness.onFx;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What the order ticket, the news list and the depot hand over to the trading system. */
class TradingHandOverTest {
    @TempDir Path home;

    @Test void theOrderTicketNamesFeeFreePiecesAndRemainder() {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        data.holdReferencePosition("1000");
        TradingDesk desk = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff()), new TradingTestDesk.Plans());

        String small = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, new BigDecimal("400"), new BigDecimal("840.00"));
        assertTrue(small.contains("Gebühr laut Tarif: 3,90 €"), small);
        assertTrue(small.contains("1.000 Stück, 0 reserviert, 1.000 frei"), small);
        assertTrue(small.contains("Danach frei: 600 Stück."), small);

        String free = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, new BigDecimal("500"), new BigDecimal("1060.00"));
        assertTrue(free.contains("Gebühr laut Tarif: 0,00 €"), free);

        String tooMany = OrderTicketNote.describe(desk, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.SELL,
                OrderDraft.Type.LIMIT, new BigDecimal("1200"), new BigDecimal("2520.00"));
        assertTrue(tooMany.contains("Es fehlen 200 freie Stück"), tooMany);
    }

    @Test void anUnconfirmedTariffAndAMissingDeskNeverReadAsFree() {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingDesk unverified = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff(VolumeOperator.GTE, false)),
                new TradingTestDesk.Plans());
        String note = OrderTicketNote.describe(unverified, TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING, OrderDraft.Side.BUY,
                OrderDraft.Type.LIMIT, new BigDecimal("500"), new BigDecimal("1060.00"));
        assertTrue(note.startsWith("Gebühr laut Tarif: unbekannt"), note);

        String none = OrderTicketNote.describe(TradingDesk.unavailable(), TradingTestDesk.PRODUCT, TradingFixtures.PRODUCT_LISTING,
                OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, new BigDecimal("500"), new BigDecimal("1060.00"));
        assertTrue(note.contains("unbekannt") && none.contains("unbekannt"), none);
        assertTrue(!none.contains("0,00"), none);
        assertEquals("", OrderTicketNote.describe(null, null, null, null, null, null, null));
    }

    @EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
    @Test void aMessageBecomesTheStartOfANewThesis() throws Exception {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingDesk desk = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff()), new TradingTestDesk.Plans());
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING)))) {
            TradePlanView view = onFx(() -> new TradePlanView(fx.context, fx.workspace));
            fx.show(view, Theme.DARK, 900, 700);
            onFx(() -> {
                TradingActions.planFor(fx.context, fx.workspace, TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING,
                        "Demo-Meldung: Auftragseingang unter Erwartung", "Demo-Agentur", TradingFixtures.NOW);
                return null;
            });
            onFx(() -> {
                assertEquals("Handelsplan · Demo Industrie AG", view.titleProperty().getValue());
                assertEquals("Demo-Meldung: Auftragseingang unter Erwartung", text(view, "#plan-event"));
                assertEquals("Demo-Agentur", text(view, "#plan-source"));
                assertEquals("02.03.2026", text(view, "#plan-published"));
                // The message alone is no plan: nothing is saved until the reasons are given.
                assertTrue(desk.plans().plans().isEmpty());
                view.close();
                return null;
            });
        }
    }
}
