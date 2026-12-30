package demo.ui.fx;

import com.aresstack.aitrader.adapter.demo.trading.DemoTradingData;
import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.application.trading.desk.TradingEnvironment;
import com.aresstack.aitrader.application.workspace.PanelKind;
import com.aresstack.aitrader.application.workspace.PanelState;
import com.aresstack.aitrader.domain.trading.TradingMode;
import com.aresstack.aitrader.domain.trading.plan.PlanLevels;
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
            // Entry, stop and target are proposed from the course of the share, so one sentence makes the plan.
            FxHarness.awaitTrue(() -> onFx(() -> !text(plan, "#plan-stop").isBlank()));
            onFx(() -> {
                type(plan, "#plan-idea", "Demo-Meldung: Auftragseingang unter Erwartung");
                open(plan, "reasons");
                type(plan, "#plan-invalidation", "Prognose für das Gesamtjahr wird gesenkt");
                fire(plan, "#plan-save");
                return null;
            });
            assertEquals(1, desk.plans().plans().size(), onFx(() -> text(plan, "#plan-status")));
            PlanLevels levels = desk.plans().plans().get(0).current().levels().orElseThrow();
            assertTrue(levels.stop().compareTo(levels.entry()) < 0 && levels.entry().compareTo(levels.target()) < 0, levels.toString());
            assertTrue(levels.maxLoss().signum() > 0 && levels.pieces().isEmpty(), "a number of pieces belongs to something that can be bought: " + levels);
            onFx(() -> {
                plan.chooseProduct(TradingFixtures.PRODUCT, TradingFixtures.referenceTerms());
                return null;
            });
            FxHarness.awaitTrue(() -> onFx(() -> !text(plan, "#plan-pieces").isBlank()));
            onFx(() -> {
                fire(plan, "#plan-save");
                open(plan, "sale");
                return null;
            });
            assertTrue(desk.plans().plans().get(0).current().levels().orElseThrow().pieces().isPresent());
            // What the depot holds stands there by itself, and half of it goes at the target.
            FxHarness.awaitTrue(() -> onFx(() -> "1000".equals(text(plan, "#exit-quantity")) && !text(plan, "#exit-planned-price-0").isBlank()));
            onFx(() -> {
                assertEquals("2,02", text(plan, "#exit-entry"));
                assertEquals("500", text(plan, "#exit-planned-quantity-0"));
                type(plan, "#exit-planned-quantity-0", "500");
                type(plan, "#exit-planned-price-0", "2,12");
                type(plan, "#exit-stress", "1,92");
                type(plan, "#exit-threshold", "1000");
                plan.exitPlan().recalculateNow();
                assertEquals("−3,90 €", text(plan, "#exit-total-net"));
                assertEquals("1,93", text(plan, "#exit-break-even"));
                open(plan, "amount");
                type(plan, "#entry-budget", "2000");
                return null;
            });
            // A fixed sum: the pieces it buys at the ask, the fee, and how far they may fall behind on the way.
            FxHarness.awaitTrue(() -> onFx(() -> text(plan, "#entry-size").contains("je Stück sind das") && !text(plan, "#entry-stress").isBlank()));
            onFx(() -> {
                assertTrue(text(plan, "#entry-size").contains("dazu 3,90 € Gebühr"), text(plan, "#entry-size"));
                assertTrue(text(plan, "#entry-stress").matches("Geht es erst abwärts, liegst du zwischendurch bis zu [\\d.,]+ € hinten\\."), text(plan, "#entry-stress"));
                String pieces = text(plan, "#entry-pieces");
                fire(plan, "#entry-take");
                assertEquals(pieces.replace(".", ""), text(plan, "#plan-pieces"), "the pieces go into the third step");
                plan.applyCss();
                plan.layout();
                UiPreview.write(plan, "trading-demo-run-plan.png");
                return null;
            });
            // The chart asks for the plan's signals of this instrument; without a rule in the plan there are none.
            assertTrue(demo.ui.fx.trading.PlanSignalMarks.load(desk, TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING).isEmpty());

            demo.ui.fx.trading.PositionsView positions = onFx(() -> new demo.ui.fx.trading.PositionsView(fx.context, fx.workspace));
            fx.show(positions, Theme.DARK, 1100, 700);
            FxHarness.awaitTrue(() -> onFx(() -> positions.lookup("#position-title") != null && positions.lookup(".position-note-title") != null));
            onFx(() -> {
                positions.applyCss();
                positions.layout();
                assertEquals(1, ((Parent) positions.lookup("#positions-list")).getChildrenUnmodifiable().size());
                assertEquals("1.000 Stück", ((javafx.scene.control.Label) positions.lookup(".position-about")).getText());
                assertEquals("Läuft nach Plan", ((javafx.scene.control.Label) positions.lookup(".position-note-title")).getText(), "the stop of the plan is a price of the share, not of the warrant");
                UiPreview.write(positions, "trading-demo-run-positions.png");
                positions.close();
                return null;
            });

            demo.ui.fx.trading.StrategiesView strategies = onFx(() -> {
                var focus = fx.workspace.focusSelection().orElseThrow();
                var made = new demo.ui.fx.trading.StrategiesView(fx.context, fx.workspace, focus::instrument);
                made.showInstrument(focus.instrument(), focus.listing());
                return made;
            });
            fx.show(strategies, Theme.DARK, 1100, 760);
            FxHarness.awaitTrue(() -> onFx(() -> !((javafx.scene.control.TableView<?>) strategies.lookup("#strategies-buy")).getItems().isEmpty()
                    && !text(strategies, "#strategy-verdict").isBlank()));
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
            // The page that was open last is open again, and the other one has kept what was typed.
            FxHarness.awaitTrue(() -> onFx(() -> plan.lookup("#entry-budget") != null && !text(plan, "#entry-size").isBlank()));
            onFx(() -> {
                open(plan, "sale");
                return null;
            });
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

    /** Without a security there is nothing to plan; the window says so and starts as soon as one is chosen. */
    @Test void withoutASecurityTheWindowWaitsForOne() throws Exception {
        TradingEnvironment environment = TradingEnvironment.forTest(TradingMode.DEMO, TradingFixtures.clock());
        TradingData data = DemoTradingData.create(environment);
        TradingDesk desk = TradingDeskAssembly.create(environment, home.resolve("trading"), data);
        try (FxHarness fx = FxHarness.create(home, desk, Map.of())) {
            demo.ui.fx.trading.TradePlanView plan = onFx(() -> new demo.ui.fx.trading.TradePlanView(fx.context, fx.workspace));
            fx.show(plan, Theme.DARK, 1000, 900);
            onFx(() -> {
                assertTrue(plan.lookup("#plan-empty").isVisible());
                assertTrue(plan.plan().isEmpty());
                plan.showInstrument(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
                return null;
            });
            FxHarness.awaitTrue(() -> onFx(() -> !plan.lookup("#plan-empty").isVisible() && !text(plan, "#plan-target").isBlank()));
            onFx(() -> {
                assertEquals(TradingTestDesk.UNDERLYING.name() + " – Handelsplan", plan.titleProperty().getValue());
                plan.close();
                return null;
            });
        } finally {
            data.close();
        }
    }

    /** Opens one of the pages below the four steps. */
    private static void open(demo.ui.fx.trading.TradePlanView plan, String page) {
        ((javafx.scene.control.ButtonBase) plan.lookup("#plan-page-" + page)).fire();
    }
}
