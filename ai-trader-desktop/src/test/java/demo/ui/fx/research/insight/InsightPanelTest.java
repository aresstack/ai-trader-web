package demo.ui.fx.research.insight;

import com.aresstack.aitrader.application.insight.AnalysisCatalog;
import com.aresstack.aitrader.application.insight.Evidence;
import com.aresstack.aitrader.application.insight.InMemoryInsightStore;
import com.aresstack.aitrader.application.insight.InsightModel;
import com.aresstack.aitrader.application.insight.Insights;
import com.aresstack.aitrader.domain.DataAvailability;
import com.aresstack.aitrader.domain.FundamentalFigure;
import com.aresstack.aitrader.domain.NewsHeadline;
import com.aresstack.aitrader.domain.SecurityFundamentals;
import com.aresstack.aitrader.domain.insight.Hypothesis;
import com.aresstack.aitrader.domain.insight.Report;
import demo.ui.fx.Theme;
import demo.ui.fx.UiPreview;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The real window on invented data: a hypothesis, its reports after one refresh, and the synthesis in full. */
@EnabledIfEnvironmentVariable(named = "AITRADER_FX_TEST", matches = "1")
class InsightPanelTest {
    private static final Instant NOW = Instant.parse("2026-12-28T12:00:00Z");

    private static final Evidence DEMO = new Evidence() {
        @Override public Optional<Prices> prices(Hypothesis.Security security, int sessions) {
            List<Bar> bars = new ArrayList<>();
            double close = 80;
            for (int index = 0; index < 260; index++) {
                close *= index < 200 ? 1.0015 : 0.997;
                bars.add(new Bar(LocalDate.of(2026, 12, 24).minusDays(259 - index), BigDecimal.valueOf(close).setScale(2, java.math.RoundingMode.HALF_UP),
                        BigDecimal.valueOf(50_000 + index * 100L)));
            }
            return Optional.of(new Prices("broker-daily", "Xetra", "EUR", bars));
        }

        @Override public Headlines headlines(Instant since) {
            return new Headlines("news", List.of(
                    new NewsHeadline("1", NOW.minus(Duration.ofHours(5)), "USA verhängen neue Zölle auf Halbleiter aus China", "Demo-Agentur"),
                    new NewsHeadline("2", NOW.minus(Duration.ofDays(2)), "China prüft Sanktionen gegen US-Chipfirmen", "Demo-Agentur"),
                    new NewsHeadline("3", NOW.minus(Duration.ofDays(3)), "Federal Reserve lässt Zinsen unverändert", "Demo-Notenbank")), "");
        }

        @Override public Optional<SecurityFundamentals> fundamentals(String isin) {
            return Optional.of(new SecurityFundamentals(isin, "", "Demo Chip AG", NOW.minus(Duration.ofDays(3)), "Demo-Informer", "",
                    DataAvailability.AVAILABLE, true, null, List.of(
                    new FundamentalFigure("Umsatz", "2024", new BigDecimal("410"), "Mio. EUR", FundamentalFigure.Kind.HISTORICAL, null),
                    new FundamentalFigure("Umsatz", "2025", new BigDecimal("472"), "Mio. EUR", FundamentalFigure.Kind.HISTORICAL, null),
                    new FundamentalFigure("Umsatz", "2026e", new BigDecimal("455"), "Mio. EUR", FundamentalFigure.Kind.ESTIMATE, null),
                    new FundamentalFigure("Gewinn je Aktie", "2024", new BigDecimal("3.10"), "EUR", FundamentalFigure.Kind.HISTORICAL, null),
                    new FundamentalFigure("Gewinn je Aktie", "2025", new BigDecimal("2.65"), "EUR", FundamentalFigure.Kind.HISTORICAL, null)),
                    List.of(), null));
        }
    };

    @Test void showsTheReportsOfAHypothesisAndGreysOutWhatNeedsOne() throws Exception {
        Platform.startup(() -> Platform.setImplicitExit(false));
        InMemoryInsightStore store = new InMemoryInsightStore();
        Insights insights = new Insights(AnalysisCatalog.standard(), store, store, store, store, DEMO, new InsightModel() {
            @Override public boolean available() { return true; }
            @Override public String conclude(String brief, String material) {
                return "Die Befunde tragen die Hypothese teilweise: Ergebnis und jüngster Kursverlauf fallen, der Umsatz wächst noch.\n\n"
                        + "Dagegen spricht, dass der Kurs über dem Durchschnitt der letzten 200 Handelstage liegt.";
            }
        }, Clock.fixed(NOW, ZoneOffset.UTC), "");
        InsightPanel[] panel = new InsightPanel[1];
        Stage[] stage = new Stage[1];
        try {
            onFx(() -> {
                panel[0] = new InsightPanel(insights, Runnable::run);
                stage[0] = new Stage();
                stage[0].setScene(new Scene((javafx.scene.Parent) panel[0].node(), 1180, 720));
                Theme.DARK.apply(stage[0].getScene());
                stage[0].show();
                return null;
            });
            settle();
            assertTrue(onFx(() -> node(panel[0], "#insight-refresh").isDisable()), "nothing to refresh without a hypothesis");
            assertTrue(onFx(() -> node(panel[0], "#insight-edit").isDisable()));
            assertFalse(onFx(() -> node(panel[0], "#insight-notice").isVisible()), "no notice while nothing is wrong");

            Hypothesis hypothesis = insights.save(new Hypothesis("", 0, "Zölle treffen Chipwerte",
                    "Neue US-Zölle belasten Halbleiterhersteller mit Absatz in China.", Hypothesis.Direction.FALLING, List.of("US", "CN"),
                    List.of("Halbleiter"), List.of(new Hypothesis.Security("DEMO00000001", "", "Demo Chip AG")), "6 Monate",
                    List.of("Die Zölle werden ausgesetzt", "Der Umsatz in China wächst im nächsten Quartal"), null, null, NOW));
            settle();
            onFx(() -> {
                @SuppressWarnings("unchecked")
                ComboBox<Hypothesis> box = (ComboBox<Hypothesis>) node(panel[0], "#insight-hypotheses");
                box.setValue(box.getItems().stream().filter(item -> item != null && item.id().equals(hypothesis.id())).findFirst().orElseThrow());
                return null;
            });
            settle();
            assertFalse(onFx(() -> node(panel[0], "#insight-refresh").isDisable()));
            onFx(() -> {
                ((javafx.scene.control.Button) node(panel[0], "#insight-refresh")).fire();
                return null;
            });
            settle();
            @SuppressWarnings("unchecked")
            List<Report> rows = onFx(() -> List.copyOf(((TableView<Report>) node(panel[0], "#insight-reports")).getItems()));
            assertEquals(5, rows.size());
            assertEquals("Synthese · Zölle treffen Chipwerte", rows.get(0).title());
            assertTrue(onFx(() -> ((Label) node(panel[0], "#insight-head")).getTooltip().getText()).contains("Beruht auf:"));
            assertEquals("Investmentanalyse · Synthese · Zölle treffen Chipwerte", onFx(() -> panel[0].title().getValue()));
            onFx(() -> {
                panel[0].node().applyCss();
                UiPreview.write(panel[0].node(), "investmentanalyse-dark.png");
                Theme.METAL.apply(stage[0].getScene());
                panel[0].node().applyCss();
                UiPreview.write(panel[0].node(), "investmentanalyse-metal.png");
                return null;
            });
        } finally {
            onFx(() -> {
                if (panel[0] != null) panel[0].close();
                if (stage[0] != null) stage[0].close();
                return null;
            });
        }
    }

    private static Node node(InsightPanel panel, String id) {
        return panel.node().lookup(id);
    }

    /** Lets queued UI work run; the panel's worker is the calling thread, so two rounds are enough. */
    private static void settle() throws Exception {
        for (int round = 0; round < 4; round++) onFx(() -> null);
    }

    private static <T> T onFx(Callable<T> operation) throws Exception {
        FutureTask<T> task = new FutureTask<>(operation);
        Platform.runLater(task);
        return task.get(10, TimeUnit.SECONDS);
    }
}
