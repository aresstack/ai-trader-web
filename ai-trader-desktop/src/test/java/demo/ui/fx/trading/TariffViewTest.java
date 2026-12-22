package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.adapter.demo.trading.cost.DemoCostCase;
import com.aresstack.aitrader.adapter.local.cost.JsonFeeTariffSource;
import com.aresstack.aitrader.application.trading.cost.CostModule;
import com.aresstack.aitrader.application.trading.cost.CostPlanning;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.domain.OrderDraft;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.cost.FeeStatus;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TableView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.trading.FxHarness.onFx;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.type;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The user's own tariff starts as an unconfirmed template with every fee unknown; he corrects the
 * rules in the table, confirms them and the cost planning uses them from then on. No file editing.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TariffViewTest {
    @TempDir Path home;

    @Test void theTemplateIsCorrectedAndConfirmedInTheTable() throws Exception {
        TradingEnvironment live = TradingEnvironment.forTest(TradingMode.LIVE, TradingFixtures.clock());
        JsonFeeTariffSource source = new JsonFeeTariffSource(home.resolve("trading"));
        CostPlanning costs = CostModule.create(live, source);
        assertEquals(FeeStatus.UNKNOWN, costs.fee(DemoCostCase.feeRequest(OrderDraft.Side.SELL, "500", "2.12", TradingFixtures.NOW, 1)).status());

        try (FxHarness fx = FxHarness.create(home, TradingTestDesk.desk(new TradingTestDesk.Data(), costs, new TradingTestDesk.Plans()), Map.of())) {
            TariffView view = onFx(() -> new TariffView(TradingMode.LIVE, source, TradingFixtures.clock()));
            fx.show(view, Theme.DARK, 1180, 520);
            onFx(() -> {
                assertTrue(text(view, "#tariff-state").contains("noch nicht bestätigt"), text(view, "#tariff-state"));
                TableView<?> rules = (TableView<?>) view.lookup("#tariff-rules");
                assertTrue(rules.getItems().size() >= 2, "the template brings placeholder rules");
                // Rules that do not apply to this depot are simply removed.
                while (rules.getItems().size() > 2) {
                    rules.getSelectionModel().select(rules.getItems().size() - 1);
                    ((Button) view.lookup("#tariff-remove")).fire();
                }
                Button confirm = (Button) view.lookup("#tariff-confirm");
                assertTrue(confirm.isDisabled(), "confirming needs the tick");

                // The placeholder rules become the ones of the synthetic price list.
                for (Object item : rules.getItems()) {
                    TariffView.Row row = (TariffView.Row) item;
                    row.venue = TradingFixtures.VENUE;
                    row.issuer = TradingFixtures.ISSUER;
                    row.side = "Verkauf";
                }
                ((TariffView.Row) rules.getItems().get(0)).minVolume = "eintausend";
                ((CheckBox) view.lookup("#tariff-compared")).setSelected(true);
                assertFalse(confirm.isDisabled());
                confirm.fire();
                assertTrue(text(view, "#tariff-status").contains("Regel 1: Schwelle"), text(view, "#tariff-status"));
                ((TariffView.Row) rules.getItems().get(0)).minVolume = "1.000";
                confirm.fire();
                assertTrue(text(view, "#tariff-status").contains("mehrdeutig"), text(view, "#tariff-status"));
                ((TariffView.Row) rules.getItems().get(0)).minVolume = "1000";
                confirm.fire();
                assertTrue(text(view, "#tariff-status").contains("Quelle"), text(view, "#tariff-status"));
                type(view, "#tariff-source", "Demo-Preisverzeichnis, Stand 01.2026");
                type(view, "#tariff-version", "demo-eigen-1");
                confirm.fire();
                assertTrue(text(view, "#tariff-status").startsWith("Gespeichert und bestätigt"), text(view, "#tariff-status"));
                assertTrue(text(view, "#tariff-state").contains("ist bestätigt"), text(view, "#tariff-state"));
                view.applyCss();
                view.layout();
                UiPreview.write(view, "tariff-confirmed-dark.png");
                return null;
            });
        }
        // The cost planning reads the confirmed file without a restart; "ab 1.000" includes 1,000.
        assertEquals("0.00", costs.fee(sale("500", "1000.00"))
                .total().orElseThrow().amount().setScale(2).toPlainString());
        assertEquals("3.90", costs.fee(sale("400", "848.00"))
                .total().orElseThrow().amount().setScale(2).toPlainString());
        assertTrue(new JsonFeeTariffSource(home.resolve("trading")).load(TradingMode.LIVE).verified());
    }

    /** A sale as the windows ask for it: the user's own tariff, so no broker is named. */
    private static com.aresstack.aitrader.domain.trading.cost.FeeRequest sale(String quantity, String volume) {
        return new com.aresstack.aitrader.domain.trading.cost.FeeRequest("", "", TradingFixtures.VENUE, TradingFixtures.ISSUER, "WARRANT",
                OrderDraft.Side.SELL, OrderDraft.Type.LIMIT, new java.math.BigDecimal(quantity),
                com.aresstack.aitrader.domain.trading.Money.eur(volume), TradingFixtures.NOW, 1);
    }

    @Test void theDemoTariffIsShownButNotEditable() throws Exception {
        JsonFeeTariffSource source = new JsonFeeTariffSource(home.resolve("trading"));
        try (FxHarness fx = FxHarness.create(home, com.aresstack.aitrader.application.trading.desk.TradingDesk.unavailable(), Map.of())) {
            TariffView view = onFx(() -> new TariffView(TradingMode.DEMO, source, TradingFixtures.clock()));
            fx.show(view, Theme.DARK, 1180, 520);
            onFx(() -> {
                assertTrue(text(view, "#tariff-state").startsWith("Demo-Tarif"), text(view, "#tariff-state"));
                assertEquals(TradingFixtures.tariff().rules().size(), ((TableView<?>) view.lookup("#tariff-rules")).getItems().size());
                assertTrue(view.lookup("#tariff-compared").isDisabled());
                assertTrue(view.lookup("#tariff-confirm").isDisabled());
                return null;
            });
        }
        assertFalse(java.nio.file.Files.exists(source.file()), "the demo mode never writes the user's tariff");
    }
}
