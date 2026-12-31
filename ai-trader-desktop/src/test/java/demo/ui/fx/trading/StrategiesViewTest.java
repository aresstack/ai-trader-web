package demo.ui.fx.trading;

import com.aresstack.aitrader.adapter.demo.trading.TradingFixtures;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceIds;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.trading.desk.TradingDesk;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.trading.strategy.CatalogStrategyIds;
import com.aresstack.aitrader.domain.trading.strategy.ReviewTrade;
import com.aresstack.aitrader.domain.trading.strategy.StrategyParameter;
import com.aresstack.aitrader.domain.trading.strategy.StrategyTrial;
import demo.ui.fx.AssembledDesk;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.present.Presentable;
import demo.ui.fx.ui.ChoiceMenu;
import javafx.css.PseudoClass;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;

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
        StrategiesView view = onFx(() -> {
            StrategiesView made = new StrategiesView(fx.context, fx.workspace, () -> TradingTestDesk.UNDERLYING);
            made.showInstrument(TradingTestDesk.UNDERLYING, TradingFixtures.UNDERLYING_LISTING);
            return made;
        });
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
        return (node instanceof Labeled labeled ? labeled.getText() : ((TextInputControl) node).getText()).replace('\u00a0', ' ');
    }

    private static void choose(ChoiceMenu<?> menu, String entry) {
        MenuItem item = menu.getItems().stream().filter(candidate -> entry.equals(candidate.getText())).findFirst().orElseThrow();
        ((RadioMenuItem) item).fire();
    }

    @Test void looksRightInBothThemesAndSizes() throws Exception {
        withDesk((fx, desk) -> {
            for (Theme theme : List.of(Theme.METAL, Theme.DARK)) {
                for (double[] size : new double[][] {{1500, 860}, {1000, 600}, {640, 820}, {575, 430}}) {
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
                TradingWorkbench.PlanRequest request = TradingWorkbench.of(fx.context).planAskedProperty().get().request();
                assertEquals(TradingTestDesk.UNDERLYING, request.instrument());
                assertTrue(request.idea().text().startsWith(row.name()), request.idea().text());
                assertEquals(row.strategy().id(), request.idea().entry().strategyId());
                view.close();
                return null;
            });
        });
    }

    /** A changed number sorts the list anew; the strategy it belongs to stays in sight, also in a small window whose list shows a few lines only. */
    @Test void aChangedNumberKeepsTheStrategyInSight() throws Exception {
        withDesk((fx, desk) -> {
            StrategiesView view = opened(fx, Theme.METAL, 575, 430);
            onFx(() -> {
                assertEquals(javafx.geometry.Orientation.VERTICAL, ((javafx.scene.control.SplitPane) view.lookup("#strategies-split")).getOrientation(),
                        "in a narrow window the list has the whole width");
                TableView<StrategyRow> table = table(view, "#strategies-buy");
                StrategyRow row = table.getItems().stream().filter(candidate -> !candidate.holding() && candidate.result() != null
                        && candidate.strategy().parameters().stream().anyMatch(parameter -> parameter.choices().isEmpty())).findFirst().orElseThrow();
                table.getSelectionModel().select(row);
                table.scrollTo(table.getItems().size() - 1);
                view.applyCss();
                view.layout();
                return null;
            });
            Thread.sleep(200);
            onFx(() -> {
                TableView<StrategyRow> table = table(view, "#strategies-buy");
                assertFalse(inSight(table), "the chosen line was scrolled out of sight");
                var parameter = table.getSelectionModel().getSelectedItem().strategy().parameters().stream().filter(each -> each.choices().isEmpty()).findFirst().orElseThrow();
                TextInputControl field = (TextInputControl) view.lookup("#strategy-parameter-" + parameter.key());
                field.setText(TradingText.input(parameter.defaultValue().add(parameter.step() == null ? java.math.BigDecimal.ONE : parameter.step())));
                view.evaluateNow();
                return null;
            });
            awaitTrue(() -> onFx(() -> !busy(view) && inSight(table(view, "#strategies-buy"))));
            onFx(() -> {
                view.close();
                return null;
            });
        });
    }

    private static boolean inSight(TableView<StrategyRow> table) {
        var flow = (javafx.scene.control.skin.VirtualFlow<?>) table.lookup(".virtual-flow");
        int index = table.getSelectionModel().getSelectedIndex();
        return flow.getFirstVisibleCell() != null && index >= flow.getFirstVisibleCell().getIndex() && index <= flow.getLastVisibleCell().getIndex();
    }

    @Test void remembersAChangedNumberThePeriodAndTheSideAfterReopening() throws Exception {
        withDesk((fx, desk) -> {
            StrategiesView view = opened(fx, Theme.METAL, 1200, 800);
            String changed = onFx(() -> {
                TableView<StrategyRow> table = table(view, "#strategies-buy");
                StrategyRow row = table.getItems().stream().filter(candidate -> !candidate.holding() && !candidate.strategy().parameters().isEmpty()
                        && candidate.strategy().parameters().get(0).choices().isEmpty() && candidate.result() != null).findFirst().orElseThrow();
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

    /** Buys on patterns: which one is picked from a list, and it finds what the chart marks, however strict that is. */
    @Test void buysOnTheChosenPatternAndFollowsTheStrictnessOfTheChart() throws Exception {
        PatternSettings before = PatternRules.inForce();
        try {
            withDesk((fx, desk) -> {
                PatternRules.use(PatternSettings.of(PatternStrictness.LOOSE));
                StrategiesView view = opened(fx, Theme.METAL, 1200, 800);
                int loose = onFx(() -> {
                    TableView<StrategyRow> table = table(view, "#strategies-buy");
                    assertFalse(reasonForBuying(view, table, "Kurs gewinnt an Fahrt").isVisible(), "the same reason every time");
                    assertTrue(reasonForBuying(view, table, "Kaufmuster in den Kerzen").isVisible(), "which pattern it was differs");
                    return row(table, "Kaufmuster in den Kerzen").trial().orElseThrow().trades().size();
                });
                // The widths of the columns follow their entries a moment later.
                Thread.sleep(700);
                onFx(() -> {
                    view.applyCss();
                    view.layout();
                    UiPreview.write(view, "strategies-patterns-purchases.png");
                    ((TabPane) view.lookup("#strategy-tabs")).getSelectionModel().select(1);
                    view.applyCss();
                    view.layout();
                    return null;
                });
                assertTrue(loose > 5, "purchases: " + loose);
                PatternRules.use(PatternSettings.of(PatternStrictness.STRICT));
                awaitTrue(() -> onFx(() -> !busy(view) && row(table(view, "#strategies-buy"), "Kaufmuster in den Kerzen").trial().orElseThrow().trades().size() < loose));

                onFx(() -> {
                    pick(view, "#strategy-parameter-strictness", "Locker");
                    pick(view, "#strategy-parameter-buyPattern", "Engulfing (bullisch)");
                    view.evaluateNow();
                    return null;
                });
                awaitTrue(() -> onFx(() -> !busy(view)));
                onFx(() -> {
                    List<ReviewTrade> trades = row(table(view, "#strategies-buy"), "Kaufmuster in den Kerzen").trial().orElseThrow().trades();
                    assertFalse(trades.isEmpty());
                    trades.forEach(trade -> assertTrue(trade.buyReason().contains("Engulfing (bullisch)"), trade.buyReason()));
                    ComboBox<?> shown = (ComboBox<?>) view.lookup("#strategy-parameter-buyPattern");
                    assertEquals("Engulfing (bullisch)", ((StrategyParameter.Choice) shown.getValue()).label());
                    view.applyCss();
                    view.layout();
                    UiPreview.write(view, "strategies-patterns.png");
                    UiPreview.write(view.lookup("#strategy-rules").getParent(), "strategies-patterns-rule.png");

                    ((ButtonBase) view.lookup("#strategy-parameters-reset")).fire();
                    return null;
                });
                awaitTrue(() -> onFx(() -> ((StrategyParameter.Choice) ((ComboBox<?>) view.lookup("#strategy-parameter-buyPattern")).getValue()).label().equals("jedem Kaufmuster")));
                onFx(() -> {
                    view.close();
                    return null;
                });
            });
        } finally {
            PatternRules.use(before);
        }
    }

    /** The hit rate beside a strategy has to be about what it does here, or say that it is not. */
    @Test void theHitRateBelongsToTheSettings() throws Exception {
        withDesk((fx, desk) -> {
            fx.context.research().provide(Evidence.class, new Measured(Map.of(EvidenceIds.strategyBuy(CatalogStrategyIds.CANDLE_PATTERNS), 46,
                    EvidenceIds.pattern("hammer"), 58)));
            StrategiesView view = opened(fx, Theme.METAL, 1500, 860);
            onFx(() -> {
                // Only what has an ISIN is known to the measurement.
                Instrument known = TradingTestDesk.UNDERLYING;
                view.showInstrument(new Instrument(known.id(), known.name(), known.venue(), known.currency(), "DE000DEMO0001", known.wkn(), known.priceFactor(),
                        known.exchangeIds(), known.symbol(), known.type()), TradingFixtures.UNDERLYING_LISTING);
                return null;
            });
            awaitTrue(() -> onFx(() -> !busy(view)));
            onFx(() -> {
                TableView<StrategyRow> table = table(view, "#strategies-buy");
                table.getSelectionModel().select(row(table, "Kaufmuster in den Kerzen"));
                ((TabPane) view.lookup("#strategy-tabs")).getSelectionModel().select(1);
                view.applyCss();
                view.layout();
                assertEquals("Bei allen Aktien: Nach 10 Tagen in 46 % höher (sonst 52 %), 214 Fälle. Kein messbarer Vorteil.", text(view, "#strategy-evidence"));
                assertEquals("46 % (sonst 52 %)", hitRate(table).getText());
                pick(view, "#strategy-parameter-strictness", "wie im Chart");
                pick(view, "#strategy-parameter-buyPattern", "Hammer");
                view.evaluateNow();
                return null;
            });
            awaitTrue(() -> onFx(() -> !busy(view)));
            onFx(() -> {
                assertTrue(text(view, "#strategy-evidence").startsWith("Bei allen Aktien: Nach 10 Tagen in 58 % höher"), text(view, "#strategy-evidence"));
                pick(view, "#strategy-parameter-strictness", PatternRules.inForce().equals(PatternSettings.of(PatternStrictness.STRICT)) ? "Locker" : "Streng");
                view.evaluateNow();
                return null;
            });
            awaitTrue(() -> onFx(() -> !busy(view)));
            onFx(() -> {
                view.applyCss();
                view.layout();
                assertTrue(text(view, "#strategy-evidence").startsWith("Bei allen Aktien, mit den üblichen Einstellungen: Nach 10 Tagen in 58 % höher"), text(view, "#strategy-evidence"));
                TableCell<?, ?> cell = hitRate(table(view, "#strategies-buy"));
                assertEquals("58 % (sonst 52 %)", cell.getText());
                assertTrue(cell.getPseudoClassStates().contains(PseudoClass.getPseudoClass("other-settings")));
                Event.fireEvent(cell, new MouseEvent(MouseEvent.MOUSE_ENTERED_TARGET, 2, 2, 2, 2, MouseButton.NONE, 0, false, false, false, false, false, false, false, false, false, false, null));
                assertTrue(cell.getTooltip().getText().startsWith("Gemessen mit den üblichen Einstellungen, nicht mit deinen."), cell.getTooltip().getText());
                ((TabPane) view.lookup("#strategy-tabs")).getSelectionModel().select(0);
                view.applyCss();
                view.layout();
                UiPreview.write(view, "strategies-hit-rate.png");
                view.close();
                return null;
            });
        });
    }

    private static TableColumn<?, ?> reasonForBuying(StrategiesView view, TableView<StrategyRow> table, String strategy) {
        table.getSelectionModel().select(row(table, strategy));
        ((TabPane) view.lookup("#strategy-tabs")).getSelectionModel().select(0);
        view.applyCss();
        view.layout();
        return ((TableView<?>) view.lookup("#strategy-purchases")).getColumns().stream().filter(column -> column.getText().equals("Warum gekauft")).findFirst().orElseThrow();
    }

    /** The cell with the hit rate in the chosen row. */
    private static TableCell<?, ?> hitRate(TableView<StrategyRow> table) {
        table.scrollTo(table.getSelectionModel().getSelectedIndex());
        table.applyCss();
        table.layout();
        return table.lookupAll(".table-cell").stream().map(node -> (TableCell<?, ?>) node)
                .filter(cell -> cell.getTableColumn() != null && cell.getTableColumn().getText().equals("Trefferquote") && cell.getIndex() == table.getSelectionModel().getSelectedIndex())
                .findFirst().orElseThrow();
    }

    /** Invented hit rates in percent by the id of the signal; everything else was not measured. */
    private record Measured(Map<String, Integer> hits) implements Evidence {
        @Override public List<EvidenceSubject> subjects() {
            return hits.keySet().stream().map(id -> new EvidenceSubject(id, EvidenceFamily.STRATEGY, id, Expectation.HIGHER, "")).toList();
        }

        @Override public Optional<EvidenceReport> report(String id, Situation situation) {
            return !situation.equals(Situation.ANY) ? Optional.empty() : subject(id).map(subject -> new EvidenceReport(subject, situation, 40, LocalDate.of(2016, 1, 4),
                    LocalDate.of(2022, 1, 3), LocalDate.of(2026, 1, 2), 0.7, List.of(new Outcome(10, 214, 150, 0.7, 0.7, hits.get(id), 0.6, 52, -0.4, 0.6, 0.6, 70, 0.1,
                    Verdict.NO_DIFFERENCE))));
        }

        @Override public Situation situation(String isin) {
            return Situation.ANY;
        }

        @Override public List<SignalDay> signals(String isin, int tradingDays) {
            return List.of();
        }

        @Override public List<SignalDay> signals(Situation.Market market, int tradingDays) {
            return List.of();
        }

        @Override public EvidenceStatus status() {
            return new EvidenceStatus(EvidenceStatus.State.READY, 0, 0, 40, LocalDate.of(2026, 1, 2), Instant.EPOCH, "");
        }

        @Override public Subscription observe(Runnable changed) {
            return () -> { };
        }
    }

    private static StrategyRow row(TableView<StrategyRow> table, String name) {
        return table.getItems().stream().filter(candidate -> candidate.name().equals(name)).findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static void pick(StrategiesView view, String id, String entry) {
        ComboBox<StrategyParameter.Choice> box = (ComboBox<StrategyParameter.Choice>) view.lookup(id);
        box.setValue(box.getItems().stream().filter(choice -> choice.label().equals(entry)).findFirst().orElseThrow());
    }
}
