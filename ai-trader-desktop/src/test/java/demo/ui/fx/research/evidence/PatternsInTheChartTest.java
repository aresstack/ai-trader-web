package demo.ui.fx.research.evidence;

import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.analysis.pattern.PatternMatch;
import com.aresstack.aitrader.analysis.pattern.PatternRules;
import com.aresstack.aitrader.analysis.pattern.PatternSettings;
import com.aresstack.aitrader.analysis.pattern.PatternStrictness;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import demo.ui.fx.DemoDesk;
import demo.ui.fx.HistoricalChartView;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.chart.CandleChart;
import demo.ui.fx.shell.PanelHost;
import demo.ui.fx.theme.ThemeManager;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;

import static demo.ui.fx.DemoDesk.await;
import static demo.ui.fx.DemoDesk.control;
import static demo.ui.fx.DemoDesk.onFx;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** In the running program: how strictly a chart recognises patterns, and what it says about how often they were right. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PatternsInTheChartTest {
    @TempDir Path home;

    @AfterEach void back() throws Exception {
        PatternRules.use(PatternSettings.defaults());
        fx(() -> ThemeManager.get().preview(Theme.METAL));
    }

    @Test void theStrictnessIsChosenInTheChartAndTheHitRateStandsAtThePattern() throws Exception {
        try (DemoDesk program = DemoDesk.open(home)) {
            program.services().provide(Evidence.class, new Measured());
            String panel = program.call("view_open", Map.of("kind", "chart", "instrument", "Demo Bank")).split(" ")[1];
            program.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", "1 Jahr"));
            // The chart the program starts with follows the new one and shows the same share, but only today.
            // Every perspective that was open has a host of its own.
            HistoricalChartView view = onFx(() -> all(all(program.stage().getScene().getRoot(), PanelHost.class).stream().map(host -> host.widget(panel))
                    .filter(Objects::nonNull).findFirst().orElseThrow(), HistoricalChartView.class).getFirst());
            CandleChart chart = view.chart();
            await("the chart found patterns", () -> onFx(() -> !chart.patterns().isEmpty()));
            int normal = onFx(() -> chart.patterns().size());

            fx(() -> ((javafx.scene.control.ButtonBase) view.lookup("#chart-patterns")).fire());
            await("the list is open", () -> onFx(() -> control("pattern-strictness", ComboBox.class).isPresent()));
            Thread.sleep(200);
            picture("pattern-list.png");
            assertEquals("54 % (52 %)", onFx(() -> control("pattern-rate-double-bottom", Label.class).orElseThrow().getText()), "every pattern of the list says it");
            choose(PatternStrictness.LOOSE);
            await("more shapes pass", () -> onFx(() -> chart.patterns().size() > normal));
            choose(PatternStrictness.STRICT);
            await("fewer shapes pass", () -> onFx(() -> chart.patterns().size() < normal));
            assertEquals(PatternStrictness.STRICT, PatternRules.inForce().strictness().orElseThrow(), "for the whole program");
            choose(PatternStrictness.LOOSE);
            await("the many are back", () -> onFx(() -> chart.patterns().size() > normal));
            fx(() -> ThemeManager.get().preview(Theme.DARK));
            Thread.sleep(200);
            picture("pattern-list-dark.png");
            fx(() -> {
                ThemeManager.get().preview(Theme.METAL);
                control("pattern-strictness", ComboBox.class).orElseThrow().getScene().getWindow().hide();
            });

            double[] symbol = onFx(() -> {
                view.applyCss();
                view.layout();
                for (PatternMatch match : chart.patterns()) {
                    if (match.kind().category() != PatternCategory.CHART || match.direction() == PatternDirection.NEUTRAL
                            || match.kind() == PatternKind.ELLIOTT_WAVE) continue;
                    double[] at = chart.patternLayer().symbolAt(match.kind());
                    if (at != null) return at;
                }
                throw new AssertionError("no formation with a direction in " + chart.patterns());
            });
            fx(() -> move(chart, symbol));
            await("the box at the symbol", () -> !said(chart).isEmpty());
            List<String> said = said(chart);
            assertEquals("Trefferquote 54 % (sonst 52 %)", said.getLast(), said.toString());
            assertTrue(said.size() <= 3, said.toString());
            program.shot("pattern-hit-rate.png");
            fx(() -> ThemeManager.get().preview(Theme.DARK));
            Thread.sleep(200);
            fx(() -> move(chart, symbol));
            Thread.sleep(200);
            program.shot("pattern-hit-rate-dark.png");
            fx(() -> ThemeManager.get().preview(Theme.METAL));

            MenuItem daily = onFx(() -> entry(view, chart.patternLayer().matchesAt(symbol[0], symbol[1]).subList(0, 1)));
            assertEquals("Trefferquote", daily.getText());
            assertFalse(daily.isDisable());
            fx(daily::fire);
            await("the card is open", () -> onFx(() -> javafx.stage.Window.getWindows().stream().anyMatch(window -> window.isShowing()
                    && window.getScene() != null && window.getScene().getRoot().lookup(".evidence-card") != null)));

            program.call("view_set", Map.of("panel", panel, "setting", "Zeitraum", "value", "Heute"));
            await("candles of minutes", () -> onFx(() -> view.settings().period() != AggregationPeriod.ONE_DAY));
            MenuItem intraday = onFx(() -> entry(view, List.of(PatternMatch.candles(PatternKind.HAMMER, 3, 3))));
            assertEquals("Trefferquote (nur bei Tageskerzen)", intraday.getText());
            assertTrue(intraday.isDisable());
        }
    }

    private static List<String> said(CandleChart chart) throws Exception {
        return onFx(() -> chart.patternLayer().describeSymbol(chart.candles().size() - 1));
    }

    private static void choose(PatternStrictness strictness) throws Exception {
        fx(() -> {
            @SuppressWarnings("unchecked") ComboBox<StrictnessChoice.Degree> choice = control("pattern-strictness", ComboBox.class).orElseThrow();
            choice.setValue(new StrictnessChoice.Degree(strictness));
        });
    }

    private static MenuItem entry(HistoricalChartView view, List<PatternMatch> matches) {
        return view.patternMenu(matches).getItems().stream().filter(item -> "evidence-open".equals(item.getId())).findFirst().orElseThrow();
    }

    private static void move(CandleChart chart, double[] at) {
        Node canvas = chart.getChildrenUnmodifiable().get(0);
        // An event without a pick carries places of the scene; the canvas gets them as its own.
        Point2D scene = canvas.localToScene(at[0], at[1]), screen = canvas.localToScreen(at[0], at[1]);
        canvas.fireEvent(new MouseEvent(MouseEvent.MOUSE_MOVED, scene.getX(), scene.getY(), screen.getX(), screen.getY(), MouseButton.NONE, 0,
                false, false, false, false, false, false, false, true, false, false, null));
    }

    private static void picture(String name) throws Exception {
        fx(() -> UiPreview.write(control("pattern-strictness", ComboBox.class).orElseThrow().getScene().getRoot(), name));
    }

    private static <T extends Node> List<T> all(Parent root, Class<T> kind) {
        List<T> found = new ArrayList<>();
        for (Node child : root.getChildrenUnmodifiable()) {
            if (kind.isInstance(child)) found.add(kind.cast(child));
            else if (child instanceof Parent parent) found.addAll(all(parent, kind));
        }
        return found;
    }

    private interface Step {
        void run() throws Exception;
    }

    private static void fx(Step step) throws Exception {
        onFx((Callable<Void>) () -> {
            step.run();
            return null;
        });
    }

    /** Every pattern was measured, and all with the same result. */
    private static final class Measured implements Evidence {
        @Override public List<EvidenceSubject> subjects() {
            return List.of();
        }

        @Override public Optional<EvidenceSubject> subject(String id) {
            return Optional.of(new EvidenceSubject(id, EvidenceFamily.CHART_PATTERN, "Doppelboden bestätigt", Expectation.HIGHER, "Ein Tagesschluss bestätigt die Form."));
        }

        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
            Outcome outcome = new Outcome(10, 214, 180, 1.1, 0.8, 54, 0.6, 52, -0.1, 1.1, 0.6, 70, 0.4, Verdict.NO_DIFFERENCE);
            return Optional.of(new EvidenceReport(subject(subjectId).orElseThrow(), situation, 512, LocalDate.of(2017, 3, 1), LocalDate.of(2023, 1, 2),
                    LocalDate.of(2026, 2, 27), 0.7, List.of(outcome)));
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
            return EvidenceStatus.NOTHING;
        }

        @Override public Subscription observe(Runnable changed) {
            return () -> { };
        }
    }
}
