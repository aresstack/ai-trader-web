package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.trading.cost.SaleLeg;
import com.aresstack.aitrader.domain.trading.cost.VolumeOperator;
import com.aresstack.aitrader.domain.trading.plan.TradePlan;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.event.ActionEvent;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.trading.FxHarness.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The fee case from the first window to the restart: a new plan window takes over the instrument
 * in focus, the plan is versioned, the product's position comes from the depot by itself, and
 * the page for selling in parts shows planned against realised amounts, fees with their certainty, the
 * remainder and the conflict between target volume and pieces. Synthetic fixtures throughout.
 */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
public class TradePlanFeeCaseTest {
    @TempDir Path home;

    @Test void thesisProductAndExitPreviewFitTogetherAndSurviveARestart() throws Exception {
        FixtureCostPlanning costs = new FixtureCostPlanning(TradingFixtures.tariff());
        feeCase(costs, () -> costs.planned, "");
    }

    /** The same path on the real cost planning with the bundled synthetic demo tariff. */
    @Test void theFeeCaseHoldsOnTheRealCostPlanning() throws Exception {
        feeCase(com.aresstack.aitrader.application.trading.cost.CostModule.create(TradingTestDesk.environment(),
                com.aresstack.aitrader.adapter.local.cost.CostStorage.tariffs(home.resolve("trading"))), null, "-real");
    }

    private void feeCase(com.aresstack.aitrader.application.trading.cost.CostPlanning costs, java.util.function.IntSupplier priced,
                         String suffix) throws Exception {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingTestDesk.Plans plans = new TradingTestDesk.Plans();
        TradingDesk desk = TradingTestDesk.desk(data, costs, plans);
        try (FxHarness fx = FxHarness.create(home, desk, Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING),
                TradingTestDesk.PRODUCT, List.of(TradingFixtures.PRODUCT_LISTING)))) {
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            TradePlanView view = onFx(() -> new TradePlanView(fx.context, fx.workspace));
            fx.show(view, Theme.DARK, 1000, 900);

            // A new window starts with the instrument in focus, not empty.
            onFx(() -> {
                assertEquals("Demo Industrie AG", view.editor().basis().share().name());
                assertEquals("Demo", text(view, "#trading-mode"));
                assertTrue(view.plan().isEmpty());
                // A plan needs one sentence why; the window says so and keeps nothing yet.
                fire(view, "#plan-save");
                assertTrue(text(view, "#plan-status").startsWith("Es fehlt noch ein Satz"), text(view, "#plan-status"));
                assertTrue(plans.plans().isEmpty());
                type(view, "#plan-idea", "Demo-Meldung: Auftragseingang unter Erwartung");
                enter(view, "#plan-entry", "100");
                enter(view, "#plan-stop", "96");
                enter(view, "#plan-target", "108");
                view.details().turnTo(PlanDetails.Page.REASONS);
                type(view, "#plan-overreaction", "Kursrückgang größer als die gemeldete Abweichung");
                type(view, "#plan-assumption", "Auftragsbestand und Marge unverändert");
                type(view, "#plan-invalidation", "Prognose für das Gesamtjahr wird gesenkt");
                fire(view, "#plan-save");
                return null;
            });
            TradePlan opened = plans.plans().get(0);
            assertEquals(TradingFixtures.NOW, opened.current().thesis().noticedAt());
            assertEquals("Kursrückgang größer als die gemeldete Abweichung", opened.current().thesis().overreaction());
            assertEquals(new BigDecimal("96"), opened.current().levels().orElseThrow().stop().stripTrailingZeros());
            int first = opened.versions().size();

            // A change appends a version that says by itself what is different; the first forecast stays as written.
            onFx(() -> {
                type(view, "#plan-invalidation", "Prognose gesenkt oder Großauftrag storniert");
                fire(view, "#plan-save");
                return null;
            });
            TradePlan revised = plans.plans().get(0);
            assertEquals(first + 1, revised.versions().size());
            assertEquals("Prognose für das Gesamtjahr wird gesenkt", revised.version(first).orElseThrow().thesis().invalidation());
            assertEquals("Begründung geändert", revised.current().reason());

            // The product comes into the plan; its position is read from the depot without a click.
            data.holdReferencePosition(TradingFixtures.REFERENCE_QUANTITY);
            onFx(() -> {
                view.chooseProduct(TradingFixtures.PRODUCT, TradingFixtures.discountCall());
                fire(view, "#plan-save");
                view.details().turnTo(PlanDetails.Page.SALE);
                return null;
            });
            ExitPlanView exit = view.exitPlan();
            onFx(() -> {
                assertEquals(TradingFixtures.PRODUCT, plans.plans().get(0).current().product().orElseThrow());
                assertEquals("1000", text(view, "#exit-quantity"));
                assertEquals("2,02", text(view, "#exit-entry"));
                assertTrue(text(view, "#exit-holdings").contains("1.000 Stück"), text(view, "#exit-holdings"));
                // Nobody can say here what a piece is worth at the target, so no sale is proposed.
                assertEquals("", text(view, "#exit-planned-price-0"));

                // A planned sale: 1,060 planned, nothing realised.
                type(view, "#exit-stress", "");
                type(view, "#exit-planned-quantity-0", "500");
                type(view, "#exit-planned-price-0", "2,12");
                // While the new answer is pending no old figure is on screen.
                assertNull(exit.result());
                assertFalse(view.lookup("#exit-result").isVisible());
                exit.recalculateNow();
                TableView<?> legs = (TableView<?>) view.lookup("#exit-legs");
                assertEquals(1, legs.getItems().size());
                SaleLeg planned = (SaleLeg) legs.getItems().get(0);
                assertEquals(SaleLeg.State.PLANNED, planned.state());
                assertEquals("+0,00 €", text(view, "#exit-realised"));
                assertFalse(view.lookup("#exit-realised").getParent().isVisible(), "nothing was sold yet, so nothing is said about it");
                assertEquals("+50,00 €", text(view, "#exit-total-gross"));
                assertEquals("500 Stück", text(view, "#exit-remainder"));
                assertTrue(text(view, "#exit-remainder-worth").contains("Jeder Cent Kursänderung macht dabei 5,00 € aus"), text(view, "#exit-remainder-worth"));

                // Remainder at a stress price below the threshold: the fee turns the total negative.
                type(view, "#exit-stress", "1,92");
                type(view, "#exit-threshold", "1000");
                exit.recalculateNow();
                assertEquals("+0,00 €", text(view, "#exit-total-gross"));
                assertEquals("−3,90 €", text(view, "#exit-total-net"));
                assertTrue(text(view, "#exit-remainder-worth").contains("im schlechten Fall 960,00 €"), text(view, "#exit-remainder-worth"));
                assertEquals("1,93", text(view, "#exit-break-even"));
                assertFalse(view.lookup("#exit-conflict").isVisible());

                // Both sales above the personal threshold need more pieces than the position holds.
                type(view, "#exit-stress", "1,80");
                exit.recalculateNow();
                assertTrue(text(view, "#exit-conflict").contains("fehlen 28 Stück"), text(view, "#exit-conflict"));
                assertFalse(((Label) view.lookup("#exit-conflict")).getTooltip().getText().isBlank());
                type(view, "#exit-stress", "1,92");
                exit.recalculateNow();
                view.applyCss();
                view.layout();
                UiPreview.write(view, "trade-plan-fee-case-dark" + suffix + ".png");
                return null;
            });

            // More pieces sold than held is refused before anything is priced.
            int pricedBefore = priced == null ? 0 : priced.getAsInt();
            onFx(() -> {
                type(view, "#exit-planned-quantity-0", "1500");
                exit.recalculateNow();
                assertTrue(((Label) view.lookup("#exit-pending")).getText().contains("Es fehlen 500 Stück"));
                type(view, "#exit-planned-quantity-0", "500");
                exit.recalculateNow();
                return null;
            });
            if (priced != null) assertEquals(pricedBefore + 1, priced.getAsInt());

            // Restart: the window shows the same plan, product and inputs; nothing is asked again.
            onFx(() -> {
                view.close();
                return null;
            });
            assertEquals(0, data.accountListenerCount(), "closing releases the account subscription");
            TradePlanView again = onFx(() -> new TradePlanView(fx.context, fx.workspace));
            fx.show(again, Theme.METAL, 1000, 900);
            onFx(() -> {
                assertEquals(first + 2, again.plan().orElseThrow().versions().size());
                assertEquals("500", text(again, "#exit-planned-quantity-0"));
                assertEquals("2,12", text(again, "#exit-planned-price-0"));
                assertEquals("1,92", text(again, "#exit-stress"));
                again.exitPlan().recalculateNow();
                assertEquals("−3,90 €", text(again, "#exit-total-net"));
                assertEquals(VolumeOperator.GT, again.exitPlan().input().personalOperator());
                again.applyCss();
                again.layout();
                UiPreview.write(again, "trade-plan-fee-case-metal" + suffix + ".png");
                again.close();
                return null;
            });
        }
    }

    @Test void anUnconfirmedTariffNeverReadsAsFree() throws Exception {
        TradingTestDesk.Data data = new TradingTestDesk.Data();
        TradingTestDesk.Plans plans = new TradingTestDesk.Plans();
        TradingDesk desk = TradingTestDesk.desk(data, new FixtureCostPlanning(TradingFixtures.tariff(VolumeOperator.GTE, false)), plans);
        plans.open(TradingFixtures.UNDERLYING, TradingFixtures.thesis(), TradePlan.OpenedFrom.OTHER);
        plans.revise(plans.plans().get(0).id(), com.aresstack.aitrader.domain.trading.plan.PlanChange.product(TradingFixtures.PRODUCT,
                TradingFixtures.discountCall(), null), "Produkt gewählt");
        data.holdReferencePosition(TradingFixtures.REFERENCE_QUANTITY);
        try (FxHarness fx = FxHarness.create(home, desk, Map.of())) {
            // While the title names nothing the window is empty, but the plans there are can be opened from its menu.
            TradePlanView view = onFx(() -> new TradePlanView(fx.context, fx.workspace));
            fx.show(view, Theme.DARK, 1000, 900);
            onFx(() -> {
                assertTrue(view.plan().isEmpty());
                assertTrue(view.lookup("#plan-empty").isVisible());
                view.planEntries().stream().filter(entry -> entry.getText() != null && entry.getText().startsWith(TradingFixtures.UNDERLYING.label())).findFirst().orElseThrow().fire();
                assertTrue(view.plan().isPresent());
                view.details().turnTo(PlanDetails.Page.SALE);
                type(view, "#exit-stress", "");
                type(view, "#exit-planned-quantity-0", "500");
                type(view, "#exit-planned-price-0", "2,12");
                view.exitPlan().recalculateNow();
                assertEquals("+50,00 €", text(view, "#exit-total-gross"));
                assertTrue(text(view, "#exit-total-net").startsWith("unbekannt"), text(view, "#exit-total-net"));
                VBox said = (VBox) view.lookup("#exit-findings");
                assertTrue(said.getChildren().stream().anyMatch(line -> ((Label) line).getText().contains("Die Preisliste ist nicht bestätigt")), "the page says why");
                assertEquals("unbekannt", text(view, "#exit-break-even"));
                view.close();
                return null;
            });
        }
    }

    public static String text(Node root, String selector) {
        Node node = root.lookup(selector);
        if (node == null) throw new AssertionError("not found: " + selector);
        return node instanceof TextInputControl input ? input.getText() : ((javafx.scene.control.Labeled) node).getText();
    }

    public static void type(Node root, String selector, String value) {
        Node node = root.lookup(selector);
        if (node == null) throw new AssertionError("not found: " + selector);
        ((TextInputControl) node).setText(value);
    }

    /** Types a value and presses Enter, as the user does it. */
    public static void enter(Node root, String selector, String value) {
        type(root, selector, value);
        root.lookup(selector).fireEvent(new ActionEvent());
    }

    public static void fire(Node root, String selector) {
        ((Button) root.lookup(selector)).fire();
    }
}
