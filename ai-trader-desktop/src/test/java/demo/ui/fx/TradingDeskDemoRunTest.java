package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.DemoTradingData;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.trading.TradingMode;
import demo.ui.fx.panel.WorkspacePanel;
import demo.ui.fx.trading.FxHarness;
import demo.ui.fx.trading.TradingPanels;
import demo.ui.fx.trading.TradingTestDesk;
import javafx.scene.Parent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import static demo.ui.fx.trading.FxHarness.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.fire;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.text;
import static demo.ui.fx.trading.TradePlanFeeCaseTest.type;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The windows on the desk exactly as the application assembles it in demo mode: real cost
 * planning, derivatives, strategies, plans, history and evaluation over the deterministic demo
 * data. Every window opens, loads by itself and closes without an error.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class TradingDeskDemoRunTest {
    @TempDir Path home;

    @Test void everyWindowRunsOnTheAssembledDemoDesk() throws Exception {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData data = DemoTradingData.create(environment);
        TradingDesk desk = TradingDeskAssembly.create(environment, home.resolve("trading"), data);
        List<Throwable> uncaught = new CopyOnWriteArrayList<>();
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING),
                TradingTestDesk.PRODUCT, List.of(TradingFixtures.PRODUCT_LISTING)))) {
            onFx(() -> {
                Thread.currentThread().setUncaughtExceptionHandler((thread, error) -> uncaught.add(error));
                return null;
            });
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            for (PanelKind kind : List.of(PanelKind.TRADE_PLAN, PanelKind.PRODUCT_COMPARISON, PanelKind.POSITIONS,
                    PanelKind.STRATEGIES, PanelKind.EVALUATION)) {
                WorkspacePanel panel = onFx(() -> TradingPanels.create(new PanelState("demo-" + kind.name(), kind, null, null, 0, 0, false),
                        fx.context, fx.workspace));
                Parent root = onFx(() -> new StackPane(panel.node()));
                fx.show(root, Theme.DARK, 1100, 760);
                Thread.sleep(600);
                onFx(() -> {
                    assertFalse(panel.title().getValue().isBlank(), kind.name());
                    UiPreview.write(root, "trading-demo-" + kind.name().toLowerCase().replace('_', '-') + ".png");
                    panel.close();
                    return null;
                });
            }
            onFx(() -> null);
        } finally {
            data.close();
        }
        assertEquals(List.of(), uncaught.stream().map(Throwable::toString).toList());
    }

    /**
     * The whole path on the assembled demo desk: thesis, product, position from the demo depot,
     * exit preview with the demo tariff, position monitoring, strategy catalogue, and a restart
     * on the same files. No binding broker function is reachable from here.
     */
    @Test void fromThesisToMonitoredPositionAndBackAfterARestart() throws Exception {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData data = DemoTradingData.create(environment);
        TradingDesk desk = TradingDeskAssembly.create(environment, home.resolve("trading"), data);
        Map<com.aresstack.aitrader.domain.Instrument, List<com.aresstack.aitrader.domain.Listing>> known = Map.of(
                TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING),
                TradingTestDesk.PRODUCT, List.of(TradingFixtures.PRODUCT_LISTING));
        try (FxHarness fx = FxHarness.create(home, desk, known)) {
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            demo.ui.fx.trading.TradePlanView plan = onFx(() -> new demo.ui.fx.trading.TradePlanView(fx.context, fx.workspace));
            fx.show(plan, Theme.DARK, 1000, 900);
            onFx(() -> {
                type(plan, "#plan-event", "Demo-Meldung: Auftragseingang unter Erwartung");
                type(plan, "#plan-overreaction", "Kursrückgang größer als die gemeldete Abweichung");
                type(plan, "#plan-assumption", "Auftragsbestand und Marge unverändert");
                type(plan, "#plan-invalidation", "Prognose für das Gesamtjahr wird gesenkt");
                type(plan, "#plan-move", "5");
                type(plan, "#plan-deadline", "23.03.2026");
                fire(plan, "#plan-save");
                return null;
            });
            assertEquals(1, desk.plans().plans().size(), onFx(() -> text(plan, "#plan-status")));
            onFx(() -> {
                plan.chooseProduct(TradingFixtures.PRODUCT, TradingFixtures.referenceTerms());
                return null;
            });
            FxHarness.awaitTrue(() -> onFx(() -> "1000".equals(text(plan, "#exit-quantity"))));
            onFx(() -> {
                assertEquals("2,02", text(plan, "#exit-entry"));
                type(plan, "#exit-planned-quantity-0", "500");
                type(plan, "#exit-planned-price-0", "2,12");
                type(plan, "#exit-stress", "1,92");
                type(plan, "#exit-threshold", "1000");
                plan.exitPlan().recalculateNow();
                assertEquals("−3,90 €", text(plan, "#exit-total-net"));
                assertTrue(text(plan, "#exit-break-even").startsWith("1,93"), text(plan, "#exit-break-even"));
                type(plan, "#entry-budget", "2000");
                return null;
            });
            // Sizing a purchase: pieces for the budget at the ask, and the stress loss is unknown
            // (never zero) as long as the plan has no valuation profile.
            FxHarness.awaitTrue(() -> onFx(() -> text(plan, "#entry-size").contains("Stück zum Brief")));
            onFx(() -> {
                assertTrue(text(plan, "#entry-size").contains("Kaufgebühr 3,90 €"), text(plan, "#entry-size"));
                assertTrue(text(plan, "#entry-stress").startsWith("unbekannt"), text(plan, "#entry-stress"));
                // The profile is set right here in the plan and becomes a version of its own.
                type(plan, "#entry-risk", "500");
                fire(plan, "#entry-profile-save");
                assertTrue(text(plan, "#entry-profile-status").startsWith("Es fehlt noch"), text(plan, "#entry-profile-status"));
                type(plan, "#entry-target", "105");
                type(plan, "#entry-days", "15");
                fire(plan, "#entry-profile-save");
                return null;
            });
            assertEquals("500", desk.plans().plans().get(0).current().profile().orElseThrow().riskBudget().amount().toPlainString());
            FxHarness.awaitTrue(() -> onFx(() -> !text(plan, "#entry-stress").equals("–") && text(plan, "#entry-size").contains("Stück zum Brief")
                    && plan.plan().orElseThrow().current().profile().isPresent()));
            Thread.sleep(500);
            onFx(() -> {
                // With the profile the scenarios run and their worst loss is shown against the risk budget.
                String stress = text(plan, "#entry-stress");
                StringBuilder reasons = new StringBuilder();
                ((javafx.scene.layout.VBox) plan.lookup("#entry-findings")).getChildren()
                        .forEach(node -> reasons.append(((javafx.scene.control.Labeled) node).getText()).append('\n'));
                // The demo product can be valued, so the stress loss is a real amount measured against the budget.
                assertTrue(stress.matches("(?s)^\\d[\\d.]*,\\d\\d €.*") && stress.contains("Risikobudget 500,00 €"),
                        stress + "\n" + reasons);
                assertFalse(reasons.toString().contains("kein Bewertungsprofil"), reasons.toString());
                plan.applyCss();
                plan.layout();
                UiPreview.write(plan, "trading-demo-run-plan.png");
                return null;
            });
            // The chart asks for the plan's signals of this instrument; without a rule in the plan there are none.
            assertTrue(demo.ui.fx.trading.PlanSignalMarks.load(desk, TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING).isEmpty());

            demo.ui.fx.trading.PositionsView positions = onFx(() -> new demo.ui.fx.trading.PositionsView(fx.context, fx.workspace));
            fx.show(positions, Theme.DARK, 1100, 700);
            FxHarness.awaitTrue(() -> onFx(() -> ((javafx.scene.control.TableView<?>) positions.lookup("#positions-table")).getItems().size() == 1));
            onFx(() -> {
                javafx.scene.control.TableView<?> table = (javafx.scene.control.TableView<?>) positions.lookup("#positions-table");
                table.getSelectionModel().select(0);
                positions.applyCss();
                positions.layout();
                assertTrue(text(positions, "#positions-holdings").contains("1.000 Stück"), text(positions, "#positions-holdings"));
                UiPreview.write(positions, "trading-demo-run-positions.png");
                positions.close();
                return null;
            });

            demo.ui.fx.trading.StrategiesView strategies = onFx(() -> new demo.ui.fx.trading.StrategiesView(fx.context, fx.workspace));
            fx.show(strategies, Theme.DARK, 1100, 760);
            FxHarness.awaitTrue(() -> onFx(() -> !((javafx.scene.control.ListView<?>) strategies.lookup("#strategy-list")).getItems().isEmpty()));
            onFx(() -> {
                ((javafx.scene.control.ListView<?>) strategies.lookup("#strategy-list")).getSelectionModel().select(0);
                strategies.evaluateNow();
                return null;
            });
            Thread.sleep(800);
            onFx(() -> {
                strategies.applyCss();
                strategies.layout();
                assertFalse(text(strategies, "#strategy-verdict").isBlank());
                UiPreview.write(strategies, "trading-demo-run-strategies.png");
                strategies.close();
                plan.close();
                return null;
            });
        } finally {
            data.close();
        }

        // Restart on the same files: the plan with its versions and the preview inputs are back.
        TradingData again = DemoTradingData.create(environment);
        TradingDesk restarted = TradingDeskAssembly.create(environment, home.resolve("trading"), again);
        try (FxHarness fx = FxHarness.create(home, restarted, known)) {
            assertEquals(1, restarted.plans().plans().size());
            demo.ui.fx.trading.TradePlanView plan = onFx(() -> new demo.ui.fx.trading.TradePlanView(fx.context, fx.workspace));
            fx.show(plan, Theme.DARK, 1000, 900);
            FxHarness.awaitTrue(() -> onFx(() -> "500".equals(text(plan, "#exit-planned-quantity-0"))));
            onFx(() -> {
                assertTrue(plan.plan().orElseThrow().versions().size() >= 2);
                plan.exitPlan().recalculateNow();
                assertEquals("−3,90 €", text(plan, "#exit-total-net"));
                plan.close();
                return null;
            });
        } finally {
            again.close();
        }
    }

    /**
     * Without a focused instrument, the plan selector itself offers the demo underlying and the
     * demo product, so the demo path needs neither the broker search nor a login.
     */
    @Test void thePlanSelectorOffersTheDemoInstruments() throws Exception {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData data = DemoTradingData.create(environment);
        TradingDesk desk = TradingDeskAssembly.create(environment, home.resolve("trading"), data);
        try (FxHarness fx = FxHarness.create(home, desk, Map.of())) {
            demo.ui.fx.trading.TradePlanView plan = onFx(() -> new demo.ui.fx.trading.TradePlanView(fx.context, fx.workspace));
            fx.show(plan, Theme.DARK, 1000, 900);
            onFx(() -> {
                javafx.scene.control.MenuItem underlying = entry(plan, "plan-demo-underlying");
                assertTrue(entry(plan, "plan-demo-product").isDisable());
                underlying.fire();
                type(plan, "#plan-event", "Demo-Meldung");
                type(plan, "#plan-overreaction", "Kursrückgang größer als die Abweichung");
                type(plan, "#plan-assumption", "Auftragsbestand unverändert");
                type(plan, "#plan-invalidation", "Prognose wird gesenkt");
                type(plan, "#plan-move", "5");
                type(plan, "#plan-deadline", "23.03.2026");
                fire(plan, "#plan-save");
                return null;
            });
            assertEquals(1, desk.plans().plans().size(), onFx(() -> text(plan, "#plan-status")));
            onFx(() -> {
                entry(plan, "plan-demo-product").fire();
                return null;
            });
            FxHarness.awaitTrue(() -> onFx(() -> "1000".equals(text(plan, "#exit-quantity"))));
        } finally {
            data.close();
        }
    }

    private static javafx.scene.control.MenuItem entry(demo.ui.fx.trading.TradePlanView plan, String id) {
        return plan.planEntries().stream().filter(item -> id.equals(item.getId())).findFirst().orElseThrow();
    }
}
