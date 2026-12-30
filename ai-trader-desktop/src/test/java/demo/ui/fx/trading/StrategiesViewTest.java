package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import demo.ui.fx.AssembledDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static demo.ui.fx.trading.FxHarness.awaitTrue;
import static demo.ui.fx.trading.FxHarness.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The strategies window on the demo desk, used the way a person does. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class StrategiesViewTest {
    @TempDir
    Path home;

    private static final Map<Instrument, List<Listing>> KNOWN = Map.of(TradingTestDesk.UNDERLYING, List.of(TradingFixtures.UNDERLYING_LISTING));

    private interface Use {
        void on(FxHarness fx, TradingDesk desk) throws Exception;
    }

    private void withDesk(Use use) throws Exception {
        try (AssembledDesk demo = AssembledDesk.demo(home); FxHarness fx = FxHarness.create(home, demo.desk(), KNOWN)) {
            fx.focus(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            use.on(fx, demo.desk());
        }
    }

    private static StrategiesView opened(FxHarness fx, Theme theme, double width, double height) throws Exception {
        StrategiesView view = onFx(() -> new StrategiesView(fx.context, fx.workspace));
        fx.show(view, theme, width, height);
        awaitTrue(() -> onFx(() -> !text(view, "#strategy-verdict").startsWith("Wird geprüft") && !busy(view)));
        return view;
    }

    private static boolean busy(StrategiesView view) {
        return view.lookup("#strategies-busy").isVisible();
    }

    @SuppressWarnings("unchecked")
    private static TableView<StrategyRow> table(StrategiesView view, String id) {
        return (TableView<StrategyRow>) view.lookup(id);
    }

    private static String text(Node root, String id) {
        Node node = root.lookup(id);
        return node instanceof Labeled labeled ? labeled.getText() : ((TextInputControl) node).getText();
    }

    private static void choose(ChoiceMenu<?> menu, String entry) {
        MenuItem item = menu.getItems().stream().filter(candidate -> entry.equals(candidate.getText())).findFirst().orElseThrow();
        ((RadioMenuItem) item).fire();
    }

    @Test void looksRightInBothThemesAndSizes() throws Exception {
        withDesk((fx, desk) -> {
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                for (double[] size : new double[][] {{1500, 860}, {1000, 600}, {640, 820}}) {
                    StrategiesView view = opened(fx, theme, size[0], size[1]);
                    Thread.sleep(700);
                    onFx(() -> {
                        view.applyCss();
                        view.layout();
                        UiPreview.write(view, "strategies-" + theme.name().toLowerCase() + "-" + (int) size[0] + ".png");
                        choose((ChoiceMenu<?>) view.lookup("#strategies-side"), "Verkaufen");
                        ((TabPane) view.lookup("#strategy-tabs")).getSelectionModel().select(size[0] > 1200 ? 1 : 2);
                        return null;
                    });
                    Thread.sleep(500);
                    onFx(() -> {
                        view.applyCss();
                        view.layout();
                        UiPreview.write(view, "strategies-sell-" + theme.name().toLowerCase() + "-" + (int) size[0] + ".png");
                        choose((ChoiceMenu<?>) view.lookup("#strategies-side"), "Kaufen");
                        view.close();
                        return null;
                    });
                }
            }
        });
    }

    @Test void opensWithEveryStrategyCheckedAgainstHoldingAndLeadsIntoThePlan() throws Exception {
        withDesk((fx, desk) -> {
            StrategiesView view = opened(fx, Theme.DARK, 1200, 800);
            onFx(() -> {
                assertEquals(TradingTestDesk.UNDERLYING.name() + " – Strategien", view.titleProperty().getValue());
                TableView<StrategyRow> table = table(view, "#strategies-buy");
                List<StrategyRow> rows = table.getItems();
                assertTrue(rows.stream().anyMatch(StrategyRow::holding), "holding is ranked among the strategies");
                List<Double> results = rows.stream().map(StrategyRow::result).filter(java.util.Objects::nonNull).toList();
                assertTrue(results.size() > 15, results.toString());
                assertEquals(results.stream().sorted(java.util.Comparator.reverseOrder()).toList(), results, "best first");
                assertFalse(text(view, "#strategy-verdict").isBlank());

                StrategyRow row = rows.stream().filter(candidate -> candidate.trial().map(StrategyTrial::closed).orElse(0) > 3).findFirst().orElseThrow();
                table.getSelectionModel().select(row);
                assertEquals(row.name(), text(view, "#strategy-name"));
                assertEquals(TradingText.signedPercent(row.result()), text(view, "#strategy-result"));
                assertTrue(text(view, "#strategy-summary").contains("Käufe in 5 Jahren"), text(view, "#strategy-summary"));

                // Every purchase is a line in the chart and a line in the table; the newest stands first.
                TableView<?> purchases = (TableView<?>) view.lookup("#strategy-purchases");
                SignalChart chart = view.detail().chart();
                int made = row.trial().orElseThrow().trades().size();
                assertEquals(made, purchases.getItems().size());

                // An advisor names the purchases and frames one; afterwards the picture is what it was.
                Presentable picture = view.presentable();
                assertFalse(picture.loading());
                List<Presentable.Item> buys = picture.all().stream().filter(item -> item.text().startsWith("Kauf am ")).toList();
                assertEquals(made, buys.size());
                assertNotNull(picture.show(buys.get(buys.size() - 1).id()).orElseThrow().area().get());
                assertTrue(picture.show("purchase-" + made).isEmpty());
                picture.release();
                assertTrue(purchases.getSelectionModel().isEmpty());
                assertEquals(made, chart.chart().drawings().drawings().size());
                purchases.getSelectionModel().select(0);
                assertEquals("purchase-" + (made - 1), chart.chart().drawings().selected().orElseThrow().id());

                ((ButtonBase) view.lookup("#strategy-to-plan")).fire();
                TradingWorkbench.PlanRequest request = TradingWorkbench.of(fx.context).planRequestProperty().get();
                assertEquals(TradingTestDesk.UNDERLYING, request.instrument());
                assertTrue(request.idea().text().startsWith(row.name()), request.idea().text());
                assertEquals(row.strategy().id(), request.idea().entry().strategyId());
                view.close();
                return null;
            });
        });
    }

    @Test void remembersAChangedNumberThePeriodAndTheSideAfterReopening() throws Exception {
        withDesk((fx, desk) -> {
            StrategiesView view = opened(fx, Theme.METAL, 1200, 800);
            String changed = onFx(() -> {
                TableView<StrategyRow> table = table(view, "#strategies-buy");
                StrategyRow row = table.getItems().stream().filter(candidate -> !candidate.holding() && !candidate.strategy().parameters().isEmpty()
                        && candidate.result() != null).findFirst().orElseThrow();
                table.getSelectionModel().select(row);
                ((TabPane) view.lookup("#strategy-tabs")).getSelectionModel().select(1);
                view.applyCss();
                view.layout();
                var parameter = row.strategy().parameters().get(0);
                TextInputControl field = (TextInputControl) view.lookup("#strategy-parameter-" + parameter.key());
                field.setText("abc");
                assertFalse(((javafx.scene.layout.VBox) view.lookup("#strategy-validation")).getChildren().isEmpty(), "a word is no number");
                field.setText(TradingText.input(parameter.defaultValue().add(parameter.step() == null ? java.math.BigDecimal.ONE : parameter.step())));
                view.evaluateNow();
                return row.strategy().id();
            });
            awaitTrue(() -> onFx(() -> !busy(view)));
            onFx(() -> {
                choose((ChoiceMenu<?>) view.lookup("#strategies-years"), "3 Jahre");
                return null;
            });
            awaitTrue(() -> onFx(() -> !busy(view)));
            onFx(() -> {
                assertTrue(text(view, "#strategy-summary").isBlank() || text(view, "#strategy-summary").contains("3 Jahren"), text(view, "#strategy-summary"));
                choose((ChoiceMenu<?>) view.lookup("#strategies-side"), "Verkaufen");
                assertTrue(view.lookup("#strategies-sell").isVisible());
                assertTrue(text(view, "#strategy-verdict").contains("Verkaufssignal"), text(view, "#strategy-verdict"));
                view.close();
                return null;
            });

            StrategiesView again = opened(fx, Theme.METAL, 1200, 800);
            onFx(() -> {
                assertTrue(again.lookup("#strategies-sell").isVisible(), "the side is remembered");
                choose((ChoiceMenu<?>) again.lookup("#strategies-side"), "Kaufen");
                assertEquals(changed, table(again, "#strategies-buy").getSelectionModel().getSelectedItem().id(), "so is the strategy");
                assertNotEquals(desk.strategies().defaults(changed).orElseThrow().parameters(), again.spec().orElseThrow().parameters(), "and its changed number");
                ((ButtonBase) again.lookup("#strategy-parameters-reset")).fire();
                assertEquals(desk.strategies().defaults(changed).orElseThrow().parameters(), again.spec().orElseThrow().parameters());
                again.close();
                return null;
            });
        });
    }
}
