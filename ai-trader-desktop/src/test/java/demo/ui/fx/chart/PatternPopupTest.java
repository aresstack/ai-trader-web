package demo.ui.fx.chart;

import com.aresstack.aitrader.analysis.evidence.PatternSubjects;
import com.aresstack.aitrader.analysis.pattern.PatternCategory;
import com.aresstack.aitrader.analysis.pattern.PatternDirection;
import com.aresstack.aitrader.analysis.pattern.PatternKind;
import com.aresstack.aitrader.application.evidence.Evidence;
import com.aresstack.aitrader.application.evidence.EvidenceStatus;
import com.aresstack.aitrader.application.port.Subscription;
import com.aresstack.aitrader.application.research.ResearchServices;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.evidence.EvidenceFamily;
import com.aresstack.aitrader.domain.evidence.EvidenceReport;
import com.aresstack.aitrader.domain.evidence.EvidenceSubject;
import com.aresstack.aitrader.domain.evidence.Expectation;
import com.aresstack.aitrader.domain.evidence.Outcome;
import com.aresstack.aitrader.domain.evidence.SignalDay;
import com.aresstack.aitrader.domain.evidence.Situation;
import com.aresstack.aitrader.domain.evidence.Verdict;
import com.aresstack.aitrader.domain.evidence.WarrantOutcome;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import demo.ui.fx.research.evidence.PatternPreferences;
import demo.ui.fx.research.evidence.PatternRecords;
import demo.ui.fx.ui.Ui;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Rectangle2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;

import static com.aresstack.aitrader.analysis.pattern.PatternKind.BULLISH_FLAG;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.CUP_AND_HANDLE;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.DOJI;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.DOUBLE_BOTTOM;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.DOUBLE_TOP;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.HAMMER;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.RECTANGLE;
import static com.aresstack.aitrader.analysis.pattern.PatternKind.TRIPLE_TOP;
import static com.aresstack.aitrader.domain.evidence.Verdict.BETTER;
import static com.aresstack.aitrader.domain.evidence.Verdict.NO_DIFFERENCE;
import static com.aresstack.aitrader.domain.evidence.Verdict.TOO_FEW;
import static com.aresstack.aitrader.domain.evidence.Verdict.WORSE;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The hit rates in the chart's list of patterns. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class PatternPopupTest {
    private final Measured measured = new Measured();
    private AggregationPeriod candles = AggregationPeriod.ONE_DAY;
    private Stage stage;
    private PatternPopup popup;

    @BeforeEach void list() throws Exception {
        try {
            Platform.startup(() -> Platform.setImplicitExit(false));
        } catch (IllegalStateException alreadyRunning) {
            // Another FX test started the toolkit.
        }
        for (PatternKind kind : PatternKind.values()) measured.put(kind, 50, 51, NO_DIFFERENCE);
        measured.put(DOUBLE_BOTTOM, 58, 52, BETTER);
        measured.put(BULLISH_FLAG, 60, 52, NO_DIFFERENCE);
        // A warning is right when the price does not stand higher.
        measured.put(DOUBLE_TOP, 46, 55, WORSE);
        measured.put(TRIPLE_TOP, 70, 50, TOO_FEW);
        measured.reports.remove(signal(CUP_AND_HANDLE));
        onFx(() -> {
            StackPane chart = new StackPane(new Label("Chart"));
            stage = new Stage();
            stage.setScene(new Scene(chart, 700, 600));
            Theme.METAL.apply(stage.getScene());
            stage.show();
            ResearchServices services = new ResearchServices();
            services.provide(Evidence.class, measured);
            popup = new PatternPopup();
            // Without a window manager the focus wanders about; the list has to stay.
            popup.setAutoHide(false);
            popup.setRecords(new PatternRecords(services, chart, () -> null), () -> candles);
            popup.show(chart, EnumSet.allOf(PatternKind.class));
            return null;
        });
    }

    @AfterEach void close() throws Exception {
        onFx(() -> {
            popup.hide();
            stage.close();
            PatternPreferences.get().bestFirst(false);
            return null;
        });
        assertTrue(measured.listeners.isEmpty(), "a closed list asks for nothing");
    }

    @Test void everyPatternSaysHowOftenItWasRightAndTheBestComeFirstOnRequest() throws Exception {
        onFx(() -> {
            assertEquals("58 % (52 %)", rate(DOUBLE_BOTTOM).getText());
            assertEquals("54 % (45 %)", rate(DOUBLE_TOP).getText());
            assertEquals("50 % (51 %)", rate(RECTANGLE).getText(), "one that breaks either way: on its way up");
            assertEquals("–", rate(TRIPLE_TOP).getText(), "too few cases");
            assertEquals("–", rate(DOJI).getText(), "nothing is expected of it");
            assertEquals("", rate(CUP_AND_HANDLE).getText(), "not measured");
            assertNull(rate(CUP_AND_HANDLE).getTooltip());
            assertTrue(bold(DOUBLE_BOTTOM) && bold(DOUBLE_TOP) && !bold(BULLISH_FLAG) && !bold(TRIPLE_TOP));
            String more = rate(DOUBLE_TOP).getTooltip().getText();
            assertTrue(more.startsWith("Doppeltop\nIn 214 Fällen nach zehn Handelstagen im Mittel ")
                    && more.contains(Ui.unitsKept("in 54 % tiefer (sonst 45 %)")), more);
            assertTrue(more.contains(Ui.unitsKept("\nMit einem Optionsschein auf steigende Kurse im Mittel -4 % (sonst -2 %), in 39 % mit Gewinn (sonst 42 %).\n")), more);

            assertEquals(PatternKind.of(PatternCategory.CHART), listed(PatternCategory.CHART));
            CheckBox box = (CheckBox) content().lookup("#pattern-double-top");
            box.fire();
            assertEquals(PatternKind.of(PatternCategory.CHART), listed(PatternCategory.CHART), "a tick moves nothing");
            picture("pattern-list-measured.png");

            click(content().lookup("#pattern-order"));
            List<PatternKind> best = listed(PatternCategory.CHART);
            assertEquals(List.of(DOUBLE_TOP, DOUBLE_BOTTOM, BULLISH_FLAG), best.subList(0, 3), "measurable ones first, then by their lead");
            assertEquals(List.of(TRIPLE_TOP, CUP_AND_HANDLE), best.subList(best.size() - 2, best.size()), "at the end the ones without a statement");
            assertEquals(PatternKind.of(PatternCategory.CANDLE).size(), listed(PatternCategory.CANDLE).size(), "every group for itself");
            assertTrue(PatternPreferences.get().bestFirst(), "remembered");
            picture("pattern-list-best.png");
            Theme.DARK.apply(content().getScene());
            picture("pattern-list-best-dark.png");

            click(content().lookup("#pattern-order"));
            assertEquals(PatternKind.of(PatternCategory.CHART), listed(PatternCategory.CHART));
            return null;
        });
    }

    @Test void newResultsGoIntoTheOpenListAndAClickShowsAllFigures() throws Exception {
        Label before = onFx(() -> rate(HAMMER));
        measured.put(HAMMER, 57, 52, BETTER);
        measured.tell();
        onFx(() -> {
            assertSame(before, rate(HAMMER), "no row moves under the mouse");
            assertEquals("57 % (52 %)", before.getText());
            assertTrue(bold(HAMMER));

            click(rate(HAMMER));
            assertEquals(List.of("Hammer"), cards());
            click(rate(DOUBLE_TOP));
            assertEquals(List.of("Doppeltop"), cards(), "the next one takes its place");
            click(rate(DOUBLE_TOP));
            assertEquals(List.of(), cards(), "the same figure again closes it");
            click(rate(CUP_AND_HANDLE));
            assertEquals(List.of(), cards(), "nothing to show");
            assertTrue(popup.isShowing(), "the list stays for the next one");
            return null;
        });

        // While the rules are new, and for candles of another length, the figures are the best there are, but pale.
        measured.current = false;
        measured.tell();
        onFx(() -> {
            assertTrue(pale(HAMMER));
            assertTrue(rate(HAMMER).getTooltip().getText().startsWith("Hammer\nNoch nach den bisherigen Regeln gemessen.\nIn 214 Fällen"), rate(HAMMER).getTooltip().getText());
            measured.current = true;
            popup.hide();
            popup.show(stage.getScene().getRoot(), EnumSet.allOf(PatternKind.class));
            assertFalse(pale(HAMMER));
            popup.hide();
            candles = AggregationPeriod.FIVE_MINUTES;
            popup.show(stage.getScene().getRoot(), EnumSet.allOf(PatternKind.class));
            assertTrue(pale(HAMMER) && rate(HAMMER).getTooltip().getText().contains("Tageskerzen"));
            return null;
        });
    }

    @Test void theCardStandsBesideTheList() throws Exception {
        onFx(() -> {
            Rectangle2D screen = Screen.getPrimary().getVisualBounds();
            for (boolean right : new boolean[] {true, false}) {
                popup.hide();
                // The list hangs from the right edge of the chart.
                stage.setX(right ? screen.getMinX() - 200 : screen.getMaxX() - 700);
                stage.setY(screen.getMinY());
                popup.show(stage.getScene().getRoot(), EnumSet.allOf(PatternKind.class));
                click(rate(HAMMER));
                Popup card = open().getFirst();
                assertSame(popup, card.getOwnerWindow(), "a click on the card is none outside the list");
                Bounds list = content().localToScreen(content().getLayoutBounds());
                Bounds beside = card.getContent().getFirst().localToScreen(card.getContent().getFirst().getLayoutBounds());
                assertEquals(6, right ? beside.getMinX() - list.getMaxX() : list.getMinX() - beside.getMaxX(), 1, "beside it, " + screen + " " + list + " " + beside);
                assertEquals(list.getMinY(), beside.getMinY(), 1);
                popup.hide();
                assertFalse(card.isShowing(), "without the list no card");
            }
            popup.show(stage.getScene().getRoot(), EnumSet.allOf(PatternKind.class));
            return null;
        });
    }

    @Test void withoutAMeasurementTheListIsAsItWas() throws Exception {
        measured.reports.clear();
        measured.tell();
        onFx(() -> {
            popup.hide();
            popup.show(stage.getScene().getRoot(), EnumSet.allOf(PatternKind.class));
            assertNull(content().lookup("#pattern-order"));
            assertEquals("", rate(HAMMER).getText());
            return null;
        });
        measured.put(HAMMER, 57, 52, BETTER);
        measured.tell();
        onFx(() -> {
            assertNotNull(content().lookup("#pattern-order"), "the caption comes with the first figures");
            assertEquals("57 % (52 %)", rate(HAMMER).getText());
            return null;
        });
    }

    private Parent content() {
        return (Parent) popup.getContent().getFirst();
    }

    private Label rate(PatternKind kind) {
        return (Label) content().lookup("#pattern-rate-" + kind.id());
    }

    private static List<Popup> open() {
        return Window.getWindows().stream().filter(window -> window instanceof Popup && window.isShowing()
                && window.getScene().getRoot().lookup(".evidence-card") != null).map(Popup.class::cast).toList();
    }

    private static List<String> cards() {
        return open().stream().map(card -> ((Label) card.getScene().lookup("#evidence-title")).getText()).toList();
    }

    private boolean bold(PatternKind kind) {
        return rate(kind).getPseudoClassStates().contains(PseudoClass.getPseudoClass("measurable"));
    }

    private boolean pale(PatternKind kind) {
        return rate(kind).getPseudoClassStates().contains(PseudoClass.getPseudoClass("reserved"));
    }

    /** The patterns of a group from top to bottom. */
    private List<PatternKind> listed(PatternCategory category) {
        List<PatternKind> kinds = new ArrayList<>();
        for (Node row : rate(HAMMER).getParent().getParent().getChildrenUnmodifiable()) {
            for (PatternKind kind : PatternKind.of(category)) if (row.lookup("#pattern-" + kind.id()) != null) kinds.add(kind);
        }
        return kinds;
    }

    private void picture(String name) {
        content().applyCss();
        content().layout();
        UiPreview.write(content(), name);
    }

    private static void click(Node node) {
        node.fireEvent(new MouseEvent(MouseEvent.MOUSE_CLICKED, 2, 2, 300, 200, MouseButton.PRIMARY, 1,
                false, false, false, false, false, false, false, true, false, false, null));
    }

    private static String signal(PatternKind kind) {
        return PatternSubjects.acting(kind, kind.direction() != PatternDirection.BEARISH);
    }

    private static <T> T onFx(Callable<T> step) throws Exception {
        return demo.ui.fx.DemoDesk.onFx(step);
    }

    private static final class Measured implements Evidence {
        final Map<String, EvidenceReport> reports = new HashMap<>();
        final List<Runnable> listeners = new CopyOnWriteArrayList<>();
        volatile boolean current = true;

        void put(PatternKind kind, double higher, double usual, Verdict verdict) {
            Expectation expectation = kind.direction() == PatternDirection.BEARISH ? Expectation.LOWER
                    : kind.direction() == PatternDirection.BULLISH || kind.category() != PatternCategory.CANDLE ? Expectation.HIGHER : Expectation.OPEN;
            EvidenceSubject subject = new EvidenceSubject(signal(kind), EvidenceFamily.CHART_PATTERN, kind.label(), expectation, "Eine Regel.");
            Outcome outcome = new Outcome(10, 214, 180, 1.1, 0.8, higher, 0.6, usual, -0.1, 1.1, 0.6, 70, 0.4, verdict)
                    .with(new WarrantOutcome(210, -4, 39, -2, 42));
            reports.put(subject.id(), new EvidenceReport(subject, Situation.ANY, 512, LocalDate.of(2017, 3, 1), LocalDate.of(2023, 1, 2),
                    LocalDate.of(2026, 12, 29), 0.7, List.of(outcome)));
        }

        void tell() {
            listeners.forEach(Runnable::run);
        }

        @Override public List<EvidenceSubject> subjects() {
            return reports.values().stream().map(EvidenceReport::subject).toList();
        }

        @Override public Optional<EvidenceReport> report(String subjectId, Situation situation) {
            return Optional.ofNullable(reports.get(subjectId));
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

        @Override public boolean current() {
            return current;
        }

        @Override public Subscription observe(Runnable changed) {
            listeners.add(changed);
            return () -> listeners.remove(changed);
        }
    }
}
